import assert from 'node:assert/strict'
import { test } from 'node:test'
import { openNewPublish, openItemEditor } from '../utils/publishNavigation.js'

function setup() {
  const app = { globalData: {} }
  const calls = []
  const notices = []
  globalThis.getApp = () => app
  globalThis.wx = {
    switchTab: options => calls.push(options),
    showToast: options => notices.push(options.title)
  }
  return { app, calls, notices }
}

test('publish navigation clears the opposite intent before opening the shared tab', () => {
  const { app, calls } = setup()
  openNewPublish('found')
  assert.equal(app.globalData.publishType, 'found')
  assert.equal(app.globalData.editItemId, null)
  openItemEditor(17)
  assert.equal(app.globalData.publishType, null)
  assert.equal(app.globalData.editItemId, 17)
  openNewPublish()
  assert.equal(app.globalData.publishType, 'lost')
  assert.equal(app.globalData.editItemId, null)
  assert.ok(calls.every(call => call.url === '/pages/publish/publish'))
})

test('failed publish navigation clears pending state and provides a safe retry message', () => {
  const { app, calls, notices } = setup()
  openItemEditor(17)
  calls[0].fail({ errMsg: 'SDK error with private details' })
  assert.equal(app.globalData.editItemId, null)
  assert.equal(app.globalData.publishType, null)
  assert.equal(app.globalData.publishNavigation, null)
  assert.deepEqual(notices, ['发布页打开失败，请重试'])
  calls[0].fail()
  assert.equal(notices.length, 1)
})

test('late navigation failures cannot remove newer or already-consumed publish intent', () => {
  const { app, calls, notices } = setup()
  openItemEditor(17)
  openItemEditor(17) // Same ID still represents a different navigation request.
  calls[0].fail()
  assert.equal(app.globalData.editItemId, 17)
  app.globalData.publishNavigation = null // Publish onShow has consumed it.
  app.globalData.editItemId = null
  calls[1].fail()
  assert.deepEqual(notices, [])
})

test('invalid edit links and synchronous SDK errors never leave an accidental edit target', () => {
  const { app, calls, notices } = setup()
  openItemEditor(null)
  assert.equal(calls.length, 0)
  assert.match(notices[0], /物品链接无效/)
  wx.switchTab = () => { throw new Error('SDK failure') }
  openNewPublish('found')
  assert.equal(app.globalData.publishType, null)
  assert.equal(app.globalData.editItemId, null)
  assert.equal(notices.at(-1), '发布页打开失败，请重试')
})
