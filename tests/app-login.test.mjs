import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import vm from 'node:vm'

const source = readFileSync(new URL('../app.js', import.meta.url), 'utf8')
  .replace(/^import .*$/gm, '')

function loadApp(devMockCode) {
  const calls = []
  let app
  const wx = {
    login: options => { calls.push('wx.login'); options.success({ code: 'real-wechat-code' }) },
    setStorageSync: (key, value) => { calls.push(['storage', key, value]) }
  }
  const authApi = {
    login: async code => {
      calls.push(['api.login', code])
      return { token: 'local-test-token', user: { id: 7, status: 'authorized', role: 'user' } }
    }
  }
  vm.runInNewContext(source, {
    App: definition => { app = definition }, authApi, DEV_MOCK_CODE: devMockCode,
    wx, console
  })
  return { app, calls }
}

test('explicit local mock login skips wx.login and initializes the session', async () => {
  const { app, calls } = loadApp('mock_openid_demo')
  await app.login()
  assert.deepEqual(calls[0], ['api.login', 'mock_openid_demo'])
  assert.equal(calls.some(call => call === 'wx.login'), false)
  assert.equal(app.globalData.userId, 7)
  assert.equal(app.globalData.isAuthenticated, true)
})

test('without local mock configuration the app uses the real WeChat code', async () => {
  const { app, calls } = loadApp('')
  await app.login()
  assert.equal(calls[0], 'wx.login')
  assert.deepEqual(calls[1], ['api.login', 'real-wechat-code'])
})
