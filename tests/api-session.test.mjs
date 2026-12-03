import assert from 'node:assert/strict'
import { test } from 'node:test'
globalThis.wx = { getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop' } }) }
const { authApi, itemApi, conversationApi, applicationApi, messageApi, aiApi, uploadImage, downloadPrivateAsset } = await import('../utils/api.js')

test('AI has a bounded request timeout and reports timeout without leaking platform diagnostics or retrying', async () => {
  setup()
  const calls = []
  wx.request = options => calls.push(options)
  const pending = aiApi.recognize('42')
  assert.equal(calls.length, 1)
  assert.equal(calls[0].timeout, 45000)
  calls[0].fail({ errMsg: 'request:fail timeout https://private.invalid?token=secret' })
  await assert.rejects(pending, error => error.code === 'REQUEST_TIMEOUT'
    && /超时/.test(error.message) && !/secret|private/.test(error.message))
  assert.equal(calls.length, 1)
})

test('AI rejects empty, partial and malformed successful responses before filling the form', async () => {
  for (const data of [{}, { success: true },
    { success: true, title: '雨伞', description: '', category: '生活用品' },
    { success: true, title: 123, description: '黑色', category: '生活用品' },
    { success: true, title: '雨伞', description: '黑色', category: '未知类别' }]) {
    setup()
    wx.request = options => options.success({ statusCode: 200, data })
    await assert.rejects(aiApi.recognize('42'), error => error.code === 'INVALID_RESPONSE')
  }
})

test('AI upstream failures retain the user session and do not masquerade as local daily quota', async () => {
  for (const [providerCode, message] of [
    ['AI_RESULT_INCOMPLETE', '识图结果不完整，请手动重试或手动填写'],
    ['AI_PROVIDER_BUSY', '识图服务暂时不可用或繁忙，请稍后手动重试或手动填写'],
    ['AI_PROVIDER_REJECTED', '识图服务拒绝了请求，请管理员检查 API Key、模型权限或参数，或手动填写'],
    ['AI_PROVIDER_TIMEOUT', '识图请求超时，请稍后手动重试或手动填写'],
    ['AI_PROVIDER_RATE_LIMITED', '识图服务当前请求频率受限，请稍后手动重试或手动填写。'],
    ['AI_PROVIDER_QUOTA_EXCEEDED', '识图服务的平台额度或账户配额暂不可用，请管理员核查；可继续手动填写。'],
    ['AI_PROVIDER_ACCOUNT_UNAVAILABLE', '识图服务的账号状态或模型权限暂不可用，请管理员核查平台设置；可继续手动填写。'],
    ['AI_PROVIDER_RESTRICTED', '识图服务当前限制了请求，请管理员核查平台状态；可继续手动填写。']
  ]) {
    const { app, setToken } = setup()
    let loginCount = 0
    app.login = () => { loginCount += 1; return Promise.resolve() }
    setToken('user-session')
    wx.request = options => options.success({ statusCode: 502,
      data: { success: false, code: providerCode, message } })
    await assert.rejects(aiApi.recognize('42'), error =>
      error.code === 502 && error.reasonCode === providerCode && error.message === message)
    assert.equal(wx.getStorageSync('token'), 'user-session')
    assert.equal(app.globalData.isAuthenticated, true)
    assert.equal(loginCount, 0)
  }
})

test('AI reason codes are allowlisted by endpoint and HTTP status without copying arbitrary codes', async () => {
  for (const [statusCode, code, expected] of [
    [429, 'AI_DAILY_LIMIT_REACHED', 'AI_DAILY_LIMIT_REACHED'],
    [502, 'AI_RESULT_INCOMPLETE', 'AI_RESULT_INCOMPLETE'],
    [502, 'AI_PROVIDER_QUOTA_EXCEEDED', 'AI_PROVIDER_QUOTA_EXCEEDED'],
    [502, 'private-provider-token', undefined],
    [429, 'AI_PROVIDER_QUOTA_EXCEEDED', undefined],
    [502, 'AI_DAILY_LIMIT_REACHED', undefined]
  ]) {
    setup()
    wx.request = options => options.success({ statusCode, data: { success: false, code, message: '安全错误' } })
    await assert.rejects(aiApi.recognize('42'), error =>
      error.code === statusCode && error.reasonCode === expected && !JSON.stringify(error).includes('private-provider-token'))
  }
  setup()
  wx.request = options => options.success({ statusCode: 429,
    data: { code: 'AI_DAILY_LIMIT_REACHED', message: '普通接口请求受限' } })
  await assert.rejects(itemApi.getItems(), error => error.code === 429 && error.reasonCode === undefined)
})

function setup({ loginPromise = null, responseStatus = 200 } = {}) {
  let token = ''
  const calls = []
  const app = {
    globalData: { loginPromise, isRelogging: false, userId: 1, isAuthenticated: true, isAdmin: false },
    login: () => Promise.resolve()
  }
  globalThis.getApp = () => app
  globalThis.wx = {
    getStorageSync: () => token,
    removeStorageSync: () => { token = '' },
    request: options => {
      calls.push(options)
      options.success({ statusCode: responseStatus, data: /\/items(?:\/my)?(?:\?|$)/.test(options.url)
        ? { items: [], total: 0 } : { ok: true } })
    }
  }
  return { app, calls, setToken: value => { token = value } }
}

test('protected reads wait for login while public discovery remains available', async () => {
  let completeLogin
  const loginPromise = new Promise(resolve => { completeLogin = resolve })
  const { calls, setToken } = setup({ loginPromise })

  const profile = authApi.getUser()
  const discovery = itemApi.getItems({ type: 'lost' })
  await discovery
  assert.equal(calls.length, 1)
  assert.match(calls[0].url, /\/items\?type=lost$/)

  setToken('signed-token')
  completeLogin()
  await profile
  assert.equal(calls.length, 2)
  assert.equal(calls[1].header.Authorization, 'Bearer signed-token')
})

test('login request itself never waits for an existing login promise', async () => {
  const { calls } = setup({ loginPromise: new Promise(() => {}) })

  await authApi.login('wechat-code')

  assert.equal(calls.length, 1)
  assert.match(calls[0].url, /\/auth\/login$/)
})

test('failed initial login prevents protected requests with a useful error', async () => {
  const { calls } = setup({ loginPromise: Promise.reject(new Error('微信登录不可用')) })

  await assert.rejects(authApi.getUser(), error => error.code === 'LOGIN_FAILED' &&
    error.message === '微信登录不可用')
  assert.equal(calls.length, 0)
})

test('concurrent unauthorized responses start one re-login', async () => {
  const { app, calls } = setup({ loginPromise: Promise.resolve(), responseStatus: 401 })
  let finishRelogin
  let loginCount = 0
  app.login = () => {
    loginCount += 1
    return new Promise(resolve => { finishRelogin = resolve })
  }

  const results = await Promise.allSettled([authApi.getUser(), itemApi.getMyItems()])

  assert.equal(calls.length, 2)
  assert.equal(loginCount, 1)
  assert.ok(results.every(result => result.status === 'rejected' && result.reason.code === 'UNAUTHORIZED'))
  finishRelogin()
  await app.globalData.loginPromise
  assert.equal(app.globalData.isRelogging, false)
})

test('a response from an old token cannot replace or log out a newer session', async () => {
  const { app, setToken } = setup()
  const calls = []
  wx.request = options => calls.push(options)
  let loginCount = 0
  app.login = () => { loginCount += 1; return Promise.resolve() }

  setToken('old-token')
  const oldProfile = authApi.getUser()
  setToken('new-token')
  calls[0].success({ statusCode: 401, data: { message: 'expired' } })

  await assert.rejects(oldProfile, error => error.code === 'SESSION_CHANGED')
  assert.equal(app.globalData.userId, 1)
  assert.equal(app.globalData.isAuthenticated, true)
  assert.equal(loginCount, 0)
})

test('media responses from an old token cannot be reused after a session change', async () => {
  const { setToken } = setup()
  const uploads = []
  const downloads = []
  wx.uploadFile = options => uploads.push(options)
  wx.downloadFile = options => downloads.push(options)

  setToken('old-token')
  const upload = uploadImage('item.jpg')
  const download = downloadPrivateAsset(10)
  setToken('new-token')
  uploads[0].success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 9 }) })
  downloads[0].success({ statusCode: 200, tempFilePath: 'old-card.jpg' })

  await assert.rejects(upload, error => error.code === 'SESSION_CHANGED')
  await assert.rejects(download, error => error.code === 'SESSION_CHANGED')
})

test('network failures display a safe, actionable message', async () => {
  setup()
  wx.request = options => options.fail({ errMsg: 'request:fail' })

  await assert.rejects(itemApi.getItems(), error => error.code === 'NETWORK_ERROR' &&
    error.message === '连接服务失败，请检查网络或稍后重试')
})

test('successful HTTP responses with HTML, null or primitive bodies fail safely', async () => {
  setup()
  for (const data of ['<!DOCTYPE html><title>Proxy error</title>', null, undefined, true, 42]) {
    wx.request = options => options.success({ statusCode: 200, data })
    await assert.rejects(itemApi.getItem(1), error => error.code === 'INVALID_RESPONSE' &&
      error.message === '服务返回数据异常，请稍后重试')
  }
})

test('HTTP 200 with explicit business failure is not reported as success', async () => {
  setup()
  wx.request = options => options.success({ statusCode: 200, data: { success: false, message: '请先完成校园认证' } })
  await assert.rejects(itemApi.publish({ title: '书包' }), error =>
    error.code === 'BUSINESS_ERROR' && error.message === '请先完成校园认证')
})

test('invalid collection envelopes do not silently become empty lists', async () => {
  setup()
  const endpoints = [
    () => itemApi.getItems(), () => itemApi.getMyItems(), () => itemApi.getCategories(),
    () => messageApi.getMessages(), () => conversationApi.getConversations(),
    () => conversationApi.getMessages(7), () => applicationApi.getMyApplications(),
    () => applicationApi.getByItem(7), () => authApi.getPendingCertifications()
  ]
  wx.request = options => options.success({ statusCode: 200, data: {} })
  for (const endpoint of endpoints) {
    await assert.rejects(endpoint(), error => error.code === 'INVALID_RESPONSE')
  }
  for (const items of [null, '[]', {}, [null], ['not-an-item']]) {
    wx.request = options => options.success({ statusCode: 200, data: { items } })
    await assert.rejects(itemApi.getItems(), error => error.code === 'INVALID_RESPONSE')
  }
})

test('real empty collections are still accepted and distinguishable from failed responses', async () => {
  setup()
  const fixtures = [
    [() => itemApi.getItems(), { items: [], total: 0 }],
    [() => itemApi.getMyItems(), []],
    [() => itemApi.getCategories(), []],
    [() => messageApi.getMessages(), { messages: [], total: 0 }],
    [() => conversationApi.getConversations(), { conversations: [] }],
    [() => conversationApi.getMessages(7), { conversation: { id: 7, status: 'open' }, messages: [], hasMore: false }],
    [() => applicationApi.getMyApplications(), []],
    [() => applicationApi.getByItem(7), []],
    [() => authApi.getPendingCertifications(), { certifications: [] }]
  ]
  for (const [endpoint, data] of fixtures) {
    wx.request = options => options.success({ statusCode: 200, data })
    assert.deepEqual(await endpoint(), data)
  }
})

test('HTML and non-text error details never reach page messages', async () => {
  const { setToken } = setup()
  setToken('signed-token')
  for (const data of [
    '<html>internal proxy details</html>', { message: { sql: 'private detail' } },
    { error: ['private detail'] }, { message: 'x'.repeat(201) }, { message: '   ' }
  ]) {
    wx.request = options => options.success({ statusCode: 502, data })
    await assert.rejects(itemApi.getItems(), error => error.code === 502 && error.message === '请求失败')
    wx.uploadFile = options => options.success({ statusCode: 502, data: JSON.stringify(data) })
    await assert.rejects(uploadImage('item.jpg'), error => error.code === 502 && error.message === '上传失败')
  }
  wx.request = options => options.success({ statusCode: 429, data: { message: ' 今日次数已用完 ' } })
  await assert.rejects(itemApi.getItems(), error => error.code === 429 && error.message === '今日次数已用完')
})

test('image upload and private download wait for login before reading the token', async () => {
  let completeLogin
  const pending = new Promise(resolve => { completeLogin = resolve })
  const { setToken } = setup({ loginPromise: pending })
  const uploads = []
  const downloads = []
  wx.uploadFile = options => {
    uploads.push(options)
    options.success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 9, url: '/api/assets/9/content' }) })
  }
  wx.downloadFile = options => {
    downloads.push(options)
    options.success({ statusCode: 200, tempFilePath: 'temp-card.jpg' })
  }

  const upload = uploadImage('temp-item.jpg')
  const download = downloadPrivateAsset(10)
  assert.equal(uploads.length, 0)
  assert.equal(downloads.length, 0)

  setToken('signed-token')
  completeLogin()
  assert.equal((await upload).assetId, '9')
  assert.equal(await download, 'temp-card.jpg')
  assert.equal(uploads[0].header.Authorization, 'Bearer signed-token')
  assert.equal(downloads[0].header.Authorization, 'Bearer signed-token')
})

test('uploaded image must have a valid asset ID and uses a canonical display URL', async () => {
  const { setToken } = setup()
  setToken('signed-token')
  const uploads = []
  wx.uploadFile = options => uploads.push(options)

  const malformed = uploadImage('bad-response.jpg')
  uploads[0].success({ statusCode: 200, data: JSON.stringify({
    success: true, assetId: '../not-an-asset', url: 'https://example.invalid/photo.jpg'
  }) })
  await assert.rejects(malformed, error => /图片信息无效/.test(error.message))

  const valid = uploadImage('item.jpg')
  uploads[1].success({ statusCode: 200, data: JSON.stringify({
    success: true, assetId: 9, url: 'https://example.invalid/photo.jpg'
  }) })
  const asset = await valid
  assert.equal(asset.assetId, '9')
  assert.match(asset.url, /\/api\/assets\/9\/content$/)
  assert.doesNotMatch(asset.url, /example\.invalid/)
})

test('failed login blocks image upload without sending an anonymous file', async () => {
  const { calls } = setup({ loginPromise: Promise.reject(new Error('微信登录不可用')) })
  wx.uploadFile = options => calls.push(options)

  await assert.rejects(uploadImage('temp-item.jpg'), error => error.code === 'LOGIN_FAILED')
  assert.equal(calls.length, 0)
})

test('missing token never sends a private image file', async () => {
  const { calls } = setup()
  wx.uploadFile = options => calls.push(options)

  await assert.rejects(uploadImage('temp-card.jpg', 'certification'), error =>
    error.code === 'UNAUTHORIZED')
  assert.equal(calls.length, 0)
})

test('expired media requests clear identity and trigger only one re-login', async () => {
  const { app, setToken } = setup({ loginPromise: Promise.resolve() })
  setToken('expired-token')
  let loginCount = 0
  let finishRelogin
  app.login = () => {
    loginCount += 1
    return new Promise(resolve => { finishRelogin = resolve })
  }
  wx.uploadFile = options => options.success({ statusCode: 401, data: '{}' })
  wx.downloadFile = options => options.success({ statusCode: 401 })

  const results = await Promise.allSettled([
    uploadImage('temp-item.jpg'), downloadPrivateAsset(12)
  ])

  assert.ok(results.every(result => result.status === 'rejected' && result.reason.code === 'UNAUTHORIZED'))
  assert.equal(loginCount, 1)
  assert.equal(app.globalData.userId, '')
  assert.equal(app.globalData.isAuthenticated, false)
  finishRelogin()
  await app.globalData.loginPromise
})
