import assert from 'node:assert/strict'
import { setTimeout as pause } from 'node:timers/promises'

// Invoked by HttpWorkflowIntegrationTest against its ephemeral server/database.
// The only platform shim is wx; page handlers and API adapters are the real code.
const fixture = JSON.parse(process.env.LOSTFOUND_WORKFLOW_FIXTURE || '{}')
assert.match(fixture.api, /^http:\/\/127\.0\.0\.1:[1-9][0-9]*\/api$/)
const app = { globalData: { loginPromise: null } }
let account
let pageImportId = 0
const pending = new Set()
const requests = []
const routes = []
const feedback = []

globalThis.require = name => {
  assert.equal(name, './runtime-config.local.js')
  return { API_BASE_URL: fixture.api }
}
globalThis.getApp = () => app
const route = options => { routes.push(options.url); options.success?.() }
globalThis.wx = {
  getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop' } }),
  getStorageSync: key => key === 'token' ? account.token : '',
  removeStorageSync: () => assert.fail('Test account must not unexpectedly expire'),
  showModal: options => options.success({ confirm: true }),
  showToast: options => feedback.push(options.title),
  showLoading: () => {}, hideLoading: () => {}, setNavigationBarTitle: () => {},
  pageScrollTo: () => {}, stopPullDownRefresh: () => {},
  navigateTo: route, switchTab: route, redirectTo: route,
  request(options) {
    // Reject all destinations outside the isolated test server, including AI.
    assert.ok(options.url.startsWith(fixture.api + '/'))
    assert.ok(!options.url.includes('/ai/'))
    const entry = { method: options.method, path: new URL(options.url).pathname, data: options.data }
    requests.push(entry)
    const operation = fetch(options.url, {
      method: options.method, headers: options.header,
      body: options.data === undefined ? undefined : JSON.stringify(options.data),
      signal: AbortSignal.timeout(5000)
    }).then(async response => {
      const data = await response.json()
      entry.status = response.status
      entry.result = data
      options.success({ statusCode: response.status, data })
    }).catch(error => options.fail({ errMsg: error.message }))
      .finally(() => pending.delete(operation))
    pending.add(operation)
  }
}

async function idle() {
  const deadline = Date.now() + 10000
  do {
    assert.ok(Date.now() < deadline, 'Page requests must finish within 10 seconds')
    await Promise.all([...pending])
    await pause(5) // Include requests started by .then/.finally callbacks.
  } while (pending.size)
}

async function until(predicate, message) {
  const deadline = Date.now() + 5000
  while (!predicate() && Date.now() < deadline) await pause(10)
  assert.ok(predicate(), message)
}

async function useRole(name) {
  await idle()
  assert.equal(pending.size, 0, 'Finish the previous account requests before switching')
  account = fixture.roles[name]
  assert.ok(account)
  Object.assign(app.globalData, { userId: account.id, isAuthenticated: true, isAdmin: false })
}

async function page(name) {
  let definition
  globalThis.Page = value => { definition = value }
  await import(`../../pages/${name}/${name}.js?http-workflow=${++pageImportId}`)
  assert.ok(definition)
  return {
    ...definition, data: structuredClone(definition.data),
    setData(update, callback) {
      for (const [key, value] of Object.entries(update)) {
        const path = key.split('.')
        let target = this.data
        for (const segment of path.slice(0, -1)) target = target[segment]
        target[path.at(-1)] = value
      }
      callback?.()
    }
  }
}

async function detail(itemId) {
  const result = await page('detail')
  result.onLoad({ id: itemId })
  result.onShow()
  await idle()
  assert.equal(result.data.error, '')
  assert.equal(result.data.authError, '')
  assert.equal(result.data.applicationLookupError, '')
  return result
}

async function apply(name, itemId, content) {
  await useRole(name)
  const result = await detail(itemId)
  assert.equal(result.data.isOwner, false)
  result.apply()
  assert.equal(result.data.applicationSheetOpen, true)
  result.onApplicationInput({ detail: { value: content } })
  result.submitApplication()
  result.submitApplication()
  await idle()
  assert.equal(result.data.applicationStatus, 'pending')
  assert.equal(result.data.applicationSheetOpen, false)
  const submitted = requests.filter(r => r.path === '/api/applications' && r.data.content === content)
  assert.equal(submitted.length, 1)
  assert.equal(submitted[0].status, 200)
  assert.deepEqual(Object.keys(submitted[0].data).sort(), ['content', 'itemId'])
  return submitted[0].result.application.id
}

async function approve(itemId, applicationId) {
  await useRole('owner')
  const result = await page('applications')
  result.onLoad({ itemId })
  await result.load()
  assert.equal(result.data.error, '')
  assert.equal(result.data.itemCanHandle, true)
  const event = { currentTarget: { dataset: { id: applicationId, action: 'accept' } } }
  result.handle(event)
  result.handle(event)
  await idle()
  assert.equal(result.data.itemCanHandle, false)
  assert.equal(result.data.itemStatus, 'processing')
  const handled = requests.filter(r => r.path === `/api/applications/${applicationId}/handle`)
  assert.equal(handled.length, 1)
  assert.equal(handled[0].status, 200)
  const conversationId = handled[0].result.conversationId
  assert.ok(routes.includes(`/pages/chat/chat?id=${conversationId}`))
  return conversationId
}

async function chat(name, conversationId) {
  await useRole(name)
  const result = await page('chat')
  result.onLoad({ id: conversationId })
  result.onShow()
  await idle()
  result.stopPolling()
  assert.equal(result.data.error, '')
  return result
}

const { itemApi, messageApi } = await import('../../utils/api.js')
for (const type of ['found', 'lost']) {
  await useRole('owner')
  const title = `页面联调${type}-${fixture.roles.owner.id}`
  const publish = await page('publish')
  publish.onLoad({})
  await idle()
  publish.setData({ type, selectedCategory: '生活用品', tagsInput: '蓝色、杯盖',
    imageAssets: fixture.assets.map(assetId => ({ assetId: String(assetId) })),
    formData: { title, location: '北校区图书馆', description: '蓝色水杯，杯盖有划痕' } })
  publish.submitForm()
  publish.submitForm()
  await idle()
  const created = requests.filter(r => r.method === 'POST' && r.path === '/api/items' && r.data.title === title)
  assert.equal(created.length, 1)
  assert.equal(created[0].status, 200)
  const itemId = created[0].result.item.id
  await until(() => routes.at(-1) === '/pages/index/index', 'Published item must return to discovery')

  const edit = await page('publish')
  edit.onLoad({ id: itemId })
  await idle()
  assert.equal(edit.data.editLoadError, '')
  assert.equal(edit.data.imageAssets.length, 2)
  assert.equal(edit.data.tagsInput, '蓝色、杯盖')
  edit.onTagsInput({ detail: { value: '蓝色、划痕' } })
  edit.deleteImage({ currentTarget: { dataset: { index: 1 } } })
  edit.submitForm()
  await idle()
  await until(() => routes.at(-1) === `/pages/detail/detail?id=${itemId}`, 'Editing must return to the edited item')
  const saved = await itemApi.getItem(itemId)
  assert.deepEqual(JSON.parse(saved.images), [fixture.assets[0]])
  assert.deepEqual(JSON.parse(saved.tags), ['蓝色', '划痕'])

  const applicationId = await apply('applicant', itemId, `我的${type}申请证明`)
  const competingId = await apply('other', itemId, `另一份${type}申请证明`)
  const conversationId = await approve(itemId, applicationId)
  const history = await page('my-claim')
  await useRole('other')
  await history.loadClaimList()
  assert.equal(history.data.claimList.find(a => a.id === competingId).status, 'closed')

  await useRole('applicant')
  const myApplications = await page('my-claim')
  await myApplications.loadClaimList()
  const accepted = myApplications.data.claimList.find(a => a.id === applicationId)
  assert.equal(accepted.type, type === 'found' ? 'claim' : 'help')
  assert.equal(accepted.status, 'accepted')
  assert.equal(accepted.conversationId, conversationId)
  assert.equal((await itemApi.getItems({ keyword: title })).total, 0)

  const sender = await chat('applicant', conversationId)
  sender.input({ detail: { value: '可以到图书馆核实' } })
  sender.send()
  sender.send()
  sender.input({ detail: { value: '下一条未发送的草稿' } })
  await idle()
  assert.equal(sender.data.draft, '下一条未发送的草稿')
  assert.equal(sender.data.messages.length, 1)
  sender.onHide()
  await useRole('owner')
  assert.equal((await messageApi.getUnreadCount()).conversationCount, 1)
  const receiver = await chat('owner', conversationId)
  assert.equal(receiver.data.messages[0].content, '可以到图书馆核实')
  assert.equal((await messageApi.getUnreadCount()).conversationCount, 0)
  receiver.input({ detail: { value: '好的，见面核实' } })
  receiver.send()
  await idle()
  assert.equal(receiver.data.messages.length, 2)
  receiver.onHide()

  let finalConversationId = conversationId
  const ownerDetail = await detail(itemId)
  assert.equal(ownerDetail.data.isOwner, true)
  assert.equal(ownerDetail.data.canInteract, false)
  if (type === 'lost') {
    ownerDetail.reopenItem()
    await idle()
    assert.equal(ownerDetail.data.item.status, 'active')
    assert.equal((await itemApi.getItems({ keyword: title })).total, 1)
    const closed = await chat('applicant', conversationId)
    assert.equal(closed.data.conversation.status, 'closed')
    assert.equal(closed.data.messages.length, 2)
    const before = requests.length
    closed.input({ detail: { value: '关闭后不应发送' } })
    closed.send()
    assert.equal(requests.length, before)
    closed.onHide()
    const newApplication = await apply('next', itemId, '重新开放后的新线索')
    finalConversationId = await approve(itemId, newApplication)
    assert.notEqual(finalConversationId, conversationId)
    await useRole('owner')
    await ownerDetail.loadItem()
    await idle()
  }
  ownerDetail.markResolved()
  await idle()
  assert.equal(ownerDetail.data.item.status, 'resolved')
  assert.equal(ownerDetail.data.canRenew, false)
  const ended = await chat(type === 'lost' ? 'next' : 'applicant', finalConversationId)
  assert.equal(ended.data.conversation.status, 'closed')
  const before = requests.length
  ended.input({ detail: { value: '结案后不应发送' } })
  ended.send()
  assert.equal(requests.length, before)
  ended.onHide()
}
assert.ok(requests.every(r => r.status === 200), 'All intended workflow requests must succeed')
console.log('MINI_PROGRAM_HTTP_WORKFLOW_OK: found/lost publish edit apply approve chat read reopen resolve')
