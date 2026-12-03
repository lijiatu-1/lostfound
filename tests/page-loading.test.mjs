import assert from 'node:assert/strict'
import { test } from 'node:test'

function setup() {
  const calls = []
  const app = { globalData: { userId: 7, isAuthenticated: true, loginPromise: null } }
  globalThis.getApp = () => app
  globalThis.wx = {
    getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop' } }),
    getStorageSync: () => '',
    request: options => calls.push(options),
    stopPullDownRefresh: () => {},
    pageScrollTo: () => {}
  }
  return { calls, app }
}

async function loadPage(name) {
  let definition
  globalThis.Page = page => { definition = page }
  await import(`../pages/${name}/${name}.js?page-loading=${name}-${++pageImportId}`)
  assert.ok(definition, `${name} must register a page`)
  return {
    ...definition,
    data: structuredClone(definition.data),
    setData(update, callback) {
      for (const [key, value] of Object.entries(update)) {
        const path = key.split('.')
        let target = this.data
        for (const segment of path.slice(0, -1)) {
          if (!target[segment]) target[segment] = {}
          target = target[segment]
        }
        target[path[path.length - 1]] = value
      }
      if (callback) callback()
    }
  }
}

const settle = () => new Promise(resolve => setImmediate(resolve))
let pageImportId = 0

test('discovery treats malformed success as an error, keeps loaded pages and can retry', async () => {
  const { calls } = setup()
  const page = await loadPage('index')
  let pending = page.loadItems()
  calls[0].success({ statusCode: 200, data: '<html>wrong API route</html>' })
  await pending
  assert.equal(page.data.loading, false)
  assert.match(page.data.error, /服务返回数据异常/)
  assert.deepEqual(page.data.items, [])

  pending = page.loadItems()
  calls[1].success({ statusCode: 200, data: { items: [{ id: 1, title: '书包' }], total: 2 } })
  await pending
  assert.equal(page.data.error, '')
  assert.equal(page.data.hasMore, true)
  pending = page.loadMore()
  calls[2].success({ statusCode: 200, data: {} })
  await pending
  assert.equal(page.data.loadingMore, false)
  assert.match(page.data.loadMoreError, /服务返回数据异常/)
  assert.deepEqual(page.data.items.map(item => item.id), [1])
  assert.equal(page.data.page, 1)

  pending = page.loadMore()
  calls[3].success({ statusCode: 200, data: { items: [{ id: 2, title: '水杯' }], total: 2 } })
  await pending
  assert.deepEqual(page.data.items.map(item => item.id), [1, 2])
  assert.equal(page.data.hasMore, false)
  assert.equal(page.data.loadMoreError, '')
})

test('invalid successful lists show errors instead of empty business state', async () => {
  const fixtures = [
    ['my-publish', page => page.loadPublishList(), 'loading', 'filteredList'],
    ['my-claim', page => page.loadClaimList(), 'loading', 'claimList'],
    ['conversations', page => page.load(), 'loading', 'conversations'],
    ['messages', page => page.loadMessages(), 'isLoading', 'messages'],
    ['admin-cert', page => page.loadPendingList(), 'isLoading', 'certList']
  ]
  for (const [name, start, loading, list] of fixtures) {
    const { calls } = setup()
    const page = await loadPage(name)
    const pending = start(page)
    calls[0].success({ statusCode: 200, data: {} })
    await pending
    await settle()
    assert.equal(page.data[loading], false, name)
    assert.match(page.data.error, /服务返回数据异常/, name)
    assert.deepEqual(page.data[list], [], name)
  }
})

test('explicit new publish asks before leaving an old edit and cancel preserves the draft', async () => {
  const { calls, app } = setup()
  const confirmations = []
  wx.setNavigationBarTitle = () => {}
  wx.showModal = options => confirmations.push(options)
  wx.hideLoading = () => {}
  const page = await loadPage('publish')
  page.activateEdit(17)
  calls[0].success({ statusCode: 200, data: {
    id: 17, type: 'lost', title: '旧帖草稿', locationName: '教学楼', description: '尚未保存', images: '[]', tags: '[]'
  } })
  await settle()
  app.globalData.publishType = 'found'
  page.onShow()
  assert.equal(confirmations.length, 1)
  assert.equal(page.data.editId, 17)
  confirmations[0].success({ confirm: false })
  assert.equal(page.data.formData.title, '旧帖草稿')
  assert.equal(page.data.editMode, true)

  app.globalData.publishType = 'found'
  page.onShow()
  confirmations[1].success({ confirm: true })
  assert.equal(page.data.editMode, false)
  assert.equal(page.data.editId, null)
  assert.equal(page.data.type, 'found')
  assert.equal(page.data.formData.title, '')
  assert.equal(app.globalData.editItemId, null)
  assert.equal(app.globalData.publishType, null)
  assert.equal(calls.length, 1)
})

test('new publish invalidates an old pending detail load without resetting a newer edit', async () => {
  const { calls, app } = setup()
  const confirmations = []
  wx.setNavigationBarTitle = () => {}
  wx.showModal = options => confirmations.push(options)
  wx.hideLoading = () => {}
  const page = await loadPage('publish')
  page.activateEdit(17)
  app.globalData.publishType = 'found'
  page.onShow()
  confirmations[0].success({ confirm: true })
  calls[0].success({ statusCode: 200, data: {
    id: 17, type: 'lost', title: '晚到的旧帖', images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.editMode, false)
  assert.equal(page.data.type, 'found')
  assert.equal(page.data.formData.title, '')

  page.activateEdit(18)
  app.globalData.publishType = 'lost'
  page.onShow()
  page.activateEdit(19)
  confirmations[1].success({ confirm: true })
  assert.equal(page.data.editMode, true)
  assert.equal(page.data.editId, 19)
})

test('explicit publish entrances declare new-post intent instead of reusing edit mode', async () => {
  const { app } = setup()
  const navigations = []
  wx.switchTab = options => navigations.push(options.url)
  const mine = await loadPage('mine')
  const myPublish = await loadPage('my-publish')
  const index = await loadPage('index')
  mine.goToPublish()
  assert.equal(app.globalData.publishType, 'lost')
  app.globalData.publishType = null
  myPublish.goPublish()
  assert.equal(app.globalData.publishType, 'lost')
  app.globalData.publishType = null
  index.goToPublish({ currentTarget: { dataset: { type: 'found' } } })
  assert.equal(app.globalData.publishType, 'found')
  assert.deepEqual(navigations, Array(3).fill('/pages/publish/publish'))
})

test('opening the same edit consumes its route intent and preserves the current draft', async () => {
  const { calls, app } = setup()
  wx.setNavigationBarTitle = () => {}
  const page = await loadPage('publish')
  page.activateEdit(17)
  page.setData({ formData: { title: '继续编辑的草稿', location: '教学楼', description: '' } })
  app.globalData.editItemId = 17
  page.onShow()
  assert.equal(app.globalData.editItemId, null)
  assert.equal(page.data.formData.title, '继续编辑的草稿')
  assert.equal(calls.length, 1)
  page.resetForm()
  page.onShow()
  assert.equal(page.data.editMode, false)
  assert.equal(calls.length, 1)
})

test('normal publish tab re-entry keeps a new-post draft without opening a discard dialog', async () => {
  setup()
  wx.showModal = () => assert.fail('normal tab re-entry must not discard the draft')
  const page = await loadPage('publish')
  page.setData({ type: 'found', formData: { title: '保留的新发布草稿', location: '图书馆', description: '' } })
  page.onShow()
  assert.equal(page.data.type, 'found')
  assert.equal(page.data.formData.title, '保留的新发布草稿')
})

test('failed mode confirmation keeps the edit draft and explains that no switch occurred', async () => {
  const { app } = setup()
  const notices = []
  let confirmation
  wx.setNavigationBarTitle = () => {}
  wx.showModal = options => { confirmation = options }
  wx.showToast = options => notices.push(options.title)
  const page = await loadPage('publish')
  page.activateEdit(17)
  page.setData({ formData: { title: '保留的编辑草稿', location: '教学楼', description: '' } })
  app.globalData.publishType = 'found'
  page.onShow()
  confirmation.fail()
  assert.equal(page.data.editId, 17)
  assert.equal(page.data.formData.title, '保留的编辑草稿')
  assert.deepEqual(notices, ['未切换，编辑草稿已保留'])
})

test('item detail loads once on entry and ignores an older response', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')

  page.onLoad({ id: 42 })
  assert.equal(calls.length, 0)
  page.onShow()
  assert.equal(calls.length, 2)
  assert.match(calls[0].url, /\/auth\/user$/)
  assert.match(calls[1].url, /\/items\/42$/)

  page.loadItem()
  assert.equal(calls.length, 3)
  calls[2].success({ statusCode: 200, data: {
    id: 42, publisherId: 9, title: '最新物品', type: 'found', status: 'active',
    images: '[]', tags: '[]', createdAt: new Date().toISOString()
  } })
  await settle()
  calls[1].success({ statusCode: 200, data: {
    id: 42, publisherId: 9, title: '旧内容', type: 'found', status: 'active',
    images: '[]', tags: '[]', createdAt: new Date().toISOString()
  } })
  await settle()

  assert.equal(page.data.item.title, '最新物品')
  assert.equal(page.data.isLoading, false)
})

test('item detail with no item ID explains the broken link instead of loading forever', async () => {
  const { calls } = setup()
  let destination = ''
  wx.switchTab = options => { destination = options.url }
  const page = await loadPage('detail')

  page.onLoad({})
  page.onShow()
  await page.retry()

  assert.equal(page.data.isLoading, false)
  assert.equal(page.data.missingItem, true)
  assert.match(page.data.error, /从发现列表重新打开/)
  assert.equal(calls.length, 0)
  page.backToDiscovery()
  assert.equal(destination, '/pages/index/index')
})

test('detail hides application actions immediately when active status is already past expiry', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.onLoad({ id: 6 })
  page.onShow()
  calls[1].success({ statusCode: 200, data: {
    id: 6, publisherId: 9, title: '过期水杯', type: 'found', status: 'active',
    expireAt: new Date(Date.now() - 60000).toISOString(), images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.isTimeExpired, true)
  assert.equal(page.data.canInteract, false)
  page.apply()
  assert.equal(calls.length, 2)
})

test('detail treats missing or invalid expireAt like my-publish for renewal', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.onLoad({ id: 9 })
  page.onShow()
  calls[1].success({ statusCode: 200, data: {
    id: 9, publisherId: 9, title: '异常到期时间', type: 'found', status: 'active',
    expireAt: 'not-a-date', images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.isTimeExpired, true)
  assert.equal(page.data.canRenew, true)

  page.itemId = 10
  const missing = page.loadItem()
  calls[2].success({ statusCode: 200, data: {
    id: 10, publisherId: 9, title: '缺失到期时间', type: 'found', status: 'active',
    images: '[]', tags: '[]'
  } })
  await missing
  assert.equal(page.data.isTimeExpired, true)
  assert.equal(page.data.canRenew, true)
})

test('detail refreshes approval status and enables applications without restarting', async () => {
  const { calls, app } = setup()
  app.globalData.isAuthenticated = false
  const page = await loadPage('detail')
  page.onLoad({ id: 8 })
  page.onShow()
  calls[1].success({ statusCode: 200, data: {
    id: 8, publisherId: 9, title: '雨伞', type: 'found', status: 'active',
    expireAt: new Date(Date.now() + 86400000).toISOString(), images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.isAuthenticated, false)
  assert.equal(page.data.authLoading, true)
  wx.showToast = () => {}
  page.apply()
  assert.equal(page.data.applicationSheetOpen, false)
  calls[0].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user' } })
  await settle()
  assert.equal(app.globalData.isAuthenticated, true)
  assert.equal(page.data.isAuthenticated, true)
  assert.match(calls[2].url, /\/applications\/my\/item\/8$/)
  calls[2].success({ statusCode: 200, data: { application: null } })
  await settle()
  page.apply()
  assert.equal(page.data.applicationSheetOpen, true)
})

test('detail shows existing application progress and does not reopen its form', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.onLoad({ id: 8 })
  page.onShow()
  calls[0].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user' } })
  calls[1].success({ statusCode: 200, data: {
    id: 8, publisherId: 9, type: 'found', status: 'active',
    expireAt: new Date(Date.now() + 86400000).toISOString(), images: '[]', tags: '[]'
  } })
  await settle()
  assert.match(calls[2].url, /\/applications\/my\/item\/8$/)
  calls[2].success({ statusCode: 200, data: { application: { id: 4, status: 'pending' } } })
  await settle()
  let destination = ''
  wx.navigateTo = options => { destination = options.url }
  page.apply()
  assert.equal(page.data.applicationSheetOpen, false)
  assert.equal(destination, '/pages/my-claim/my-claim')
  assert.equal(calls.length, 3)
})

test('detail retries an uncertain application lookup before allowing a new request', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.setData({ item: { id: 8, type: 'lost', status: 'active' }, canInteract: true,
    isAuthenticated: true, applicationLookupError: '网络错误' })
  page.apply()
  assert.equal(page.data.applicationSheetOpen, false)
  assert.match(calls[0].url, /\/applications\/my\/item\/8$/)
  calls[0].success({ statusCode: 200, data: { application: null } })
  await settle()
  page.apply()
  assert.equal(page.data.applicationSheetOpen, true)
})

test('detail closes an application draft when the item stops accepting requests', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.itemId = 8
  page.setData({ item: { id: 8, type: 'found', status: 'active' }, canInteract: true,
    isAuthenticated: true, applicationSheetOpen: true, applicationDraft: '旧申请草稿' })
  page.loadItem()
  calls[0].success({ statusCode: 200, data: {
    id: 8, publisherId: 9, type: 'found', status: 'processing', images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.canInteract, false)
  assert.equal(page.data.applicationSheetOpen, false)
  page.submitApplication()
  assert.equal(calls.length, 1)
})

test('accepted applicant can find the read-only chat route from a processing item', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.onLoad({ id: 8 })
  page.onShow()
  calls[0].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user' } })
  calls[1].success({ statusCode: 200, data: {
    id: 8, publisherId: 9, type: 'found', status: 'processing', images: '[]', tags: '[]'
  } })
  await settle()
  assert.match(calls[2].url, /\/applications\/my\/item\/8$/)
  calls[2].success({ statusCode: 200, data: { application: { id: 4, status: 'accepted' } } })
  await settle()
  assert.equal(page.data.canInteract, false)
  assert.equal(page.data.applicationStatus, 'accepted')
  page.apply()
  assert.equal(calls.length, 3)
  let destination = ''
  wx.navigateTo = options => { destination = options.url }
  page.goToMyApplications()
  assert.equal(destination, '/pages/my-claim/my-claim')
})

test('detail application sheet accepts multiline proof and preserves draft after a failed request', async () => {
  const { calls } = setup()
  wx.showToast = () => {}
  const page = await loadPage('detail')
  page.setData({ item: { id: 8, type: 'found', status: 'active' }, canInteract: true,
    isAuthenticated: true, authLoading: false })

  page.apply()
  page.apply()
  assert.equal(page.data.applicationSheetOpen, true)
  page.submitApplication()
  assert.equal(calls.length, 0)
  page.onApplicationInput({ detail: { value: '杯底有姓名贴\n侧面有划痕' } })
  page.submitApplication()
  assert.equal(calls.length, 1)
  assert.deepEqual(calls[0].data, { itemId: 8, content: '杯底有姓名贴\n侧面有划痕' })
  page.submitApplication()
  page.closeApplicationSheet()
  assert.equal(calls.length, 1)
  assert.equal(page.data.applicationSheetOpen, true)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.applying, false)
  assert.equal(page.data.applicationDraft, '杯底有姓名贴\n侧面有划痕')
  page.submitApplication()
  assert.equal(calls.length, 2)
  calls[1].success({ statusCode: 200, data: { success: true } })
  await settle()
  assert.equal(page.data.applicationSheetOpen, false)
  assert.equal(page.data.applicationDraft, '')
})

test('detail owner actions allow only one request until the refreshed status arrives', async () => {
  const { calls } = setup()
  let confirmation
  let modalCount = 0
  wx.showModal = options => { confirmation = options; modalCount += 1 }
  wx.showToast = () => {}
  const page = await loadPage('detail')
  page.itemId = 8
  page.setData({ item: { id: 8, type: 'found', status: 'processing' }, isOwner: true,
    authLoading: false })

  page.reopenItem()
  page.reopenItem()
  assert.equal(modalCount, 1)
  confirmation.success({ confirm: true })
  assert.match(calls[0].url, /\/items\/8\/reopen$/)
  page.markResolved()
  assert.equal(calls.length, 1)
  calls[0].success({ statusCode: 200, data: { success: true } })
  await settle()
  assert.equal(page.data.ownerAction, 'reopen')
  assert.match(calls[1].url, /\/items\/8$/)
  calls[1].success({ statusCode: 200, data: {
    id: 8, publisherId: 7, type: 'found', status: 'active', images: '[]', tags: '[]',
    expireAt: new Date(Date.now() + 86400000).toISOString()
  } })
  await settle()
  assert.equal(page.data.ownerAction, '')
  assert.equal(page.data.item.status, 'active')
})

test('detail owner action unlocks after cancellation or request failure', async () => {
  const { calls } = setup()
  let confirmation
  let modalCount = 0
  wx.showModal = options => { confirmation = options; modalCount += 1 }
  wx.showToast = () => {}
  const page = await loadPage('detail')
  page.setData({ item: { id: 8, status: 'active' }, isOwner: true, authLoading: false })

  page.markResolved()
  confirmation.success({ confirm: false })
  assert.equal(page.data.ownerAction, '')
  page.markResolved()
  confirmation.success({ confirm: true })
  assert.equal(calls.length, 1)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.ownerAction, '')
  page.markResolved()
  assert.equal(modalCount, 3)

  page.setData({ item: { id: 8, status: 'resolved' }, ownerAction: '', canRenew: false })
  page.renewItem()
  assert.equal(calls.length, 1)
})

test('detail comment keeps text typed while a previous comment is sending', async () => {
  const { calls } = setup()
  wx.showToast = () => {}
  const page = await loadPage('detail')
  page.setData({ item: { id: 8, type: 'lost', status: 'active' }, canInteract: true,
    isAuthenticated: true, commentContent: '第一条线索' })

  page.submitComment()
  page.submitComment()
  assert.equal(calls.length, 1)
  page.onCommentInput({ detail: { value: '接着输入的新线索' } })
  calls[0].success({ statusCode: 200, data: { success: true } })
  await settle()
  assert.equal(page.data.commentContent, '接着输入的新线索')
  assert.equal(page.data.commentSubmitting, false)
  assert.match(calls[1].url, /\/comments\/item\/8$/)
  calls[1].success({ statusCode: 200, data: [] })
  await settle()
})

test('detail ignores stale comment responses after a newer refresh', async () => {
  const { calls } = setup()
  const page = await loadPage('detail')
  page.setData({ item: { id: 8, type: 'lost' } })

  page.loadComments(8)
  page.loadComments(8)
  calls[1].success({ statusCode: 200, data: [{ id: 2, content: '最新线索' }] })
  await settle()
  calls[0].success({ statusCode: 200, data: [{ id: 1, content: '旧线索' }] })
  await settle()
  assert.deepEqual(page.data.comments.map(comment => comment.id), [2])
})

test('auth page refreshes approval status whenever shown', async () => {
  const { calls, app } = setup()
  app.globalData.isAuthenticated = false
  const page = await loadPage('auth')
  page.onShow()
  assert.match(calls[0].url, /\/auth\/user$/)
  calls[0].success({ statusCode: 200, data: { id: 7, status: 'pending', role: 'user' } })
  await settle()
  assert.equal(app.globalData.isAuthenticated, false)
  page.onShow()
  calls[1].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user' } })
  await settle()
  assert.equal(page.data.status, 'authorized')
  assert.equal(app.globalData.isAuthenticated, true)
})

test('pending campus certification is shown as pending and cannot be submitted twice', async () => {
  const { calls } = setup()
  const page = await loadPage('auth')
  page.onShow()
  calls[0].success({ statusCode: 200, data: {
    id: 7, status: 'unauthorized', certificationStatus: 'pending', role: 'user'
  } })
  await settle()
  assert.equal(page.data.certificationStatus, 'pending')
  page.submitCertification()
  assert.equal(calls.length, 1)
})

test('campus certification rejects oversized fields before requesting and accepts trimmed boundary lengths', async () => {
  const { calls } = setup()
  wx.getStorageSync = () => 'signed-token'
  let toast = ''
  wx.showToast = options => { toast = options.title }
  const page = await loadPage('auth')
  page.setData({ statusLoading: false, cardPhotoAssetId: '33',
    formData: { realName: '测'.repeat(101), studentId: '20260001' } })
  page.submitCertification()
  assert.equal(calls.length, 0)
  assert.match(toast, /100.*50/)
  assert.equal(page.data.isSubmitting, false)
  page.setData({ formData: { realName: '测试同学', studentId: 'X'.repeat(51) } })
  page.submitCertification()
  assert.equal(calls.length, 0)
  page.setData({ formData: { realName: ` ${'测'.repeat(100)} `, studentId: ` ${'X'.repeat(50)} ` } })
  page.submitCertification()
  assert.equal(calls.length, 1)
  assert.equal(calls[0].data.realName.length, 100)
  assert.equal(calls[0].data.studentId.length, 50)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.isSubmitting, false)
})

test('campus card picker and upload are single-flight and cannot be submitted early', async () => {
  const { calls } = setup()
  wx.getStorageSync = () => 'signed-token'
  let actionSheet
  let mediaPicker
  let upload
  let sheetCount = 0
  let toast = ''
  wx.showActionSheet = options => { actionSheet = options; sheetCount += 1 }
  wx.chooseMedia = options => { mediaPicker = options }
  wx.uploadFile = options => { upload = options }
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = options => { toast = options.title }
  const page = await loadPage('auth')
  page.setData({ statusLoading: false, formData: { realName: '张同学', studentId: '20260001' } })

  page.chooseCardPhoto()
  page.chooseCardPhoto()
  assert.equal(sheetCount, 1)
  assert.equal(page.data.photoUploading, true)
  actionSheet.success({ tapIndex: 1 })
  mediaPicker.success({ tempFiles: [{ tempFilePath: 'campus-card.jpg' }] })
  assert.equal(upload.formData.purpose, 'certification')
  page.submitCertification()
  assert.match(toast, /正在上传/)
  assert.equal(calls.length, 0)

  upload.success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 33 }) })
  await settle()
  assert.equal(page.data.cardPhotoAssetId, '33')
  assert.equal(page.data.photoUploading, false)
  page.submitCertification()
  assert.equal(calls.length, 1)
  assert.equal(calls[0].data.cardPhotoAssetId, '33')
  calls[0].fail(new Error('offline'))
  await settle()
})

test('pending certification invalidates an unfinished campus card upload', async () => {
  const { calls } = setup()
  wx.getStorageSync = () => 'signed-token'
  let actionSheet
  let mediaPicker
  let upload
  wx.showActionSheet = options => { actionSheet = options }
  wx.chooseMedia = options => { mediaPicker = options }
  wx.uploadFile = options => { upload = options }
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  const page = await loadPage('auth')
  page.setData({ statusLoading: false })

  page.chooseCardPhoto()
  actionSheet.success({ tapIndex: 1 })
  mediaPicker.success({ tempFiles: [{ tempFilePath: 'campus-card.jpg' }] })
  assert.equal(page.data.photoUploading, true)
  page.loadUserStatus()
  calls[0].success({ statusCode: 200, data: {
    id: 7, status: 'unauthorized', certificationStatus: 'pending', role: 'user'
  } })
  await settle()
  assert.equal(page.data.photoUploading, false)
  upload.success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 33 }) })
  await settle()
  assert.equal(page.data.cardPhotoAssetId, '')
  assert.equal(page.data.certificationStatus, 'pending')
})

test('auth page ignores an older status response after a newer approval', async () => {
  const { calls, app } = setup()
  const page = await loadPage('auth')
  page.onShow()
  page.loadUserStatus()
  calls[1].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user' } })
  await settle()
  calls[0].success({ statusCode: 200, data: { id: 7, status: 'pending', role: 'user' } })
  await settle()
  assert.equal(page.data.status, 'authorized')
  assert.equal(app.globalData.isAuthenticated, true)
})

test('conversation list loads once on entry and ignores stale results', async () => {
  const { calls } = setup()
  const page = await loadPage('conversations')
  const createdAt = new Date(Date.now() - 2 * 24 * 60 * 60 * 1000).toISOString()
  const lastActivityAt = new Date(Date.now() - 11 * 60 * 1000).toISOString()

  page.onShow()
  assert.equal(calls.length, 1)
  page.load()
  assert.equal(calls.length, 2)
  calls[1].success({ statusCode: 200, data: { conversations: [{ id: 2, itemTitle: '新会话', createdAt, lastActivityAt }] } })
  await settle()
  calls[0].success({ statusCode: 200, data: { conversations: [{ id: 1, itemTitle: '旧会话' }] } })
  await settle()

  assert.equal(page.data.conversations[0].itemTitle, '新会话')
  assert.equal(page.data.conversations[0].timeAgo, '11分钟前')
  assert.equal(page.data.loading, false)
})

test('received applications fetch only after onShow', async () => {
  const { calls } = setup()
  const page = await loadPage('applications')

  page.onLoad({ itemId: 42 })
  assert.equal(calls.length, 0)
  page.onShow()
  assert.equal(calls.length, 2)
  assert.match(calls[0].url, /\/applications\/item\/42$/)
  assert.match(calls[1].url, /\/items\/42$/)
})

test('received applications show an actionable error when opened without an item', async () => {
  const { calls } = setup()
  const page = await loadPage('applications')

  page.onLoad({})
  page.onShow()

  assert.equal(page.data.loading, false)
  assert.equal(page.data.missingItem, true)
  assert.match(page.data.error, /从物品详情重新进入/)
  page.retry()
  assert.equal(calls.length, 0)
})

test('application approval allows only one confirmation and request until it finishes', async () => {
  const { calls } = setup()
  let modal
  let modalCount = 0
  let navigatedTo = ''
  wx.showModal = options => { modal = options; modalCount += 1 }
  wx.showToast = () => {}
  wx.navigateTo = options => { navigatedTo = options.url }
  const page = await loadPage('applications')
  page.onLoad({ itemId: 42 })
  page.setData({ itemCanHandle: true })
  const event = { currentTarget: { dataset: { id: 9, action: 'accept' } } }

  page.handle(event)
  page.handle(event)
  assert.equal(modalCount, 1)
  assert.equal(calls.length, 0)
  assert.equal(page.data.handlingId, 9)
  modal.success({ confirm: true })
  assert.equal(calls.length, 1)
  assert.match(calls[0].url, /\/applications\/9\/handle$/)
  assert.deepEqual(calls[0].data, { action: 'accept' })
  page.handle(event)
  assert.equal(calls.length, 1)

  calls[0].success({ statusCode: 200, data: { success: true, conversationId: 15 } })
  await settle()
  assert.equal(page.data.handlingId, null)
  assert.equal(navigatedTo, '/pages/chat/chat?id=15')
})

test('cancelled or failed application handling unlocks the action buttons', async () => {
  const { calls } = setup()
  let modal
  wx.showModal = options => { modal = options }
  wx.showToast = () => {}
  const page = await loadPage('applications')
  page.setData({ itemCanHandle: true })
  const event = { currentTarget: { dataset: { id: 9, action: 'reject' } } }

  page.handle(event)
  modal.success({ confirm: false })
  assert.equal(page.data.handlingId, null)
  assert.equal(calls.length, 0)

  page.handle(event)
  modal.success({ confirm: true })
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.handlingId, null)
  assert.equal(page.data.handlingAction, '')
})

test('received applications require renewal when item expiry precedes the status job', async () => {
  const { calls } = setup()
  let destination = ''
  let toast = ''
  wx.navigateTo = options => { destination = options.url }
  wx.showToast = options => { toast = options.title }
  const page = await loadPage('applications')
  page.onLoad({ itemId: 42 })
  page.onShow()
  calls[0].success({ statusCode: 200, data: [{ id: 9, status: 'pending' }] })
  calls[1].success({ statusCode: 200, data: {
    id: 42, status: 'active', expireAt: new Date(Date.now() - 60_000).toISOString()
  } })
  await settle()
  assert.equal(page.data.itemExpired, true)
  assert.equal(page.data.itemCanHandle, false)
  page.handle({ currentTarget: { dataset: { id: 9, action: 'accept' } } })
  assert.match(toast, /先延期/)
  assert.equal(calls.length, 2)
  page.goToItem()
  assert.equal(destination, '/pages/detail/detail?id=42')
})

test('deleted item detail does not erase the owners application history', async () => {
  const { calls } = setup()
  const page = await loadPage('applications')
  page.onLoad({ itemId: 42 })
  page.onShow()
  calls[0].success({ statusCode: 200, data: [{ id: 9, status: 'closed', itemTitle: '旧水杯' }] })
  calls[1].success({ statusCode: 404, data: { message: '物品已移除' } })
  await settle()

  assert.equal(page.data.error, '')
  assert.equal(page.data.applications.length, 1)
  assert.equal(page.data.applications[0].itemTitle, '旧水杯')
  assert.equal(page.data.itemCanHandle, false)
  assert.equal(page.data.itemStateRetryable, false)
  assert.match(page.data.itemStateError, /仅供查看/)
})

test('temporary item status failure keeps received applications read-only and retryable', async () => {
  const { calls } = setup()
  const page = await loadPage('applications')
  page.onLoad({ itemId: 43 })
  page.onShow()
  calls[0].success({ statusCode: 200, data: [{ id: 10, status: 'pending', itemTitle: '蓝色背包' }] })
  calls[1].fail({ errMsg: 'offline' })
  await settle()

  assert.equal(page.data.applications.length, 1)
  assert.equal(page.data.itemCanHandle, false)
  assert.equal(page.data.itemStateRetryable, true)
  assert.match(page.data.itemStateError, /重试/)
})

test('my applications ignore an older request and keep the matching chat link', async () => {
  const { calls } = setup()
  const page = await loadPage('my-claim')

  page.onShow()
  page.loadClaimList()
  calls[1].success({ statusCode: 200, data: [{ id: 2, itemId: 5, status: 'accepted' }] })
  await settle()
  assert.match(calls[2].url, /\/conversations$/)
  calls[2].success({ statusCode: 200, data: {
    conversations: [{ id: 8, applicationId: 2 }]
  } })
  await settle()
  calls[0].success({ statusCode: 200, data: [{ id: 1, itemId: 4, status: 'pending' }] })
  await settle()

  assert.deepEqual(page.data.claimList.map(app => app.id), [2])
  assert.equal(page.data.claimList[0].conversationId, 8)
  assert.equal(calls.length, 3)
})

test('my applications do not request private chats when none can have a chat', async () => {
  const { calls } = setup()
  const page = await loadPage('my-claim')

  page.onShow()
  calls[0].success({ statusCode: 200, data: [] })
  await settle()
  assert.equal(calls.length, 1)
  assert.equal(page.data.conversationError, '')
  assert.deepEqual(page.data.claimList, [])

  page.onShow()
  calls[1].success({ statusCode: 200, data: [{ id: 2, status: 'pending' }] })
  await settle()
  assert.equal(calls.length, 2)
  assert.equal(page.data.claimList[0].status, 'pending')
  assert.equal(page.data.conversationError, '')
})

test('removed item keeps its application history without opening a missing detail page', async () => {
  const { calls } = setup()
  const navigations = []
  const notices = []
  wx.navigateTo = options => navigations.push(options.url)
  wx.showToast = options => notices.push(options.title)
  const page = await loadPage('my-claim')

  page.onShow()
  calls[0].success({ statusCode: 200, data: [
    { id: 1, itemId: 9, itemTitle: '旧雨伞', itemRemoved: true, status: 'closed' },
    { id: 2, itemId: 10, itemTitle: '水杯', itemRemoved: false, status: 'pending' }
  ] })
  await settle()
  assert.equal(page.data.claimList.length, 2)

  page.goToDetail({ currentTarget: { dataset: { applicationId: 1 } } })
  assert.deepEqual(navigations, [])
  assert.match(notices[0], /物品已移除/)

  page.goToDetail({ currentTarget: { dataset: { applicationId: 2 } } })
  assert.deepEqual(navigations, ['/pages/detail/detail?id=10'])
})

test('admin review never attaches an old card photo to a different applicant', async () => {
  const { calls } = setup()
  wx.getStorageSync = () => 'signed-token'
  const downloads = []
  wx.downloadFile = options => downloads.push(options)
  const page = await loadPage('admin-cert')
  page.setData = function (updates) {
    for (const [key, value] of Object.entries(updates)) {
      const nested = /^certList\[(\d+)\]\.(\w+)$/.exec(key)
      if (nested) this.data.certList[Number(nested[1])][nested[2]] = value
      else this.data[key] = value
    }
  }

  page.onShow()
  calls[0].success({ statusCode: 200, data: { certifications: [{ id: 1, cardPhoto: '11' }] } })
  await settle()
  assert.equal(downloads.length, 1)

  page.loadPendingList()
  calls[1].success({ statusCode: 200, data: { certifications: [{ id: 2, cardPhoto: '22' }] } })
  await settle()
  assert.equal(downloads.length, 2)

  downloads[0].success({ statusCode: 200, tempFilePath: 'old-card.jpg' })
  await settle()
  assert.equal(page.data.certList[0].cardLocalUrl, undefined)
  let reviewModalCount = 0
  wx.showModal = () => { reviewModalCount += 1 }
  wx.showToast = () => {}
  page.handleReview({ currentTarget: { dataset: { id: 2, action: 'accept' } } })
  assert.equal(reviewModalCount, 0)

  downloads[1].success({ statusCode: 200, tempFilePath: 'new-card.jpg' })
  await settle()
  assert.equal(page.data.certList[0].id, 2)
  assert.equal(page.data.certList[0].cardLocalUrl, 'new-card.jpg')
  page.handleReview({ currentTarget: { dataset: { id: 2, action: 'accept' } } })
  assert.equal(reviewModalCount, 1)
})

test('admin review allows only one confirmation and request until completion', async () => {
  const { calls } = setup()
  let modal
  let modalCount = 0
  wx.showModal = options => { modal = options; modalCount += 1 }
  wx.showToast = () => {}
  const page = await loadPage('admin-cert')
  page.setData({ isLoading: false, certList: [{ id: 2, cardLocalUrl: 'card.jpg' }] })
  const event = { currentTarget: { dataset: { id: 2, action: 'accept' } } }

  page.handleReview(event)
  page.handleReview(event)
  assert.equal(modalCount, 1)
  assert.equal(page.data.reviewingId, 2)
  modal.success({ confirm: true })
  assert.equal(calls.length, 1)
  page.handleReview(event)
  assert.equal(calls.length, 1)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.reviewingId, null)

  page.handleReview(event)
  assert.equal(modalCount, 2)
  modal.success({ confirm: false })
  assert.equal(page.data.reviewingId, null)
})

test('discovery loads further pages and discards a response from the previous filter', async () => {
  const { calls } = setup()
  const page = await loadPage('index')

  const first = page.loadItems()
  assert.match(calls[0].url, /\/items\?page=1&pageSize=20$/)
  calls[0].success({ statusCode: 200, data: {
    items: Array.from({ length: 20 }, (_, index) => ({ id: index + 1, type: 'found' })), total: 25
  } })
  await first
  assert.equal(page.data.hasMore, true)

  const more = page.loadMore()
  assert.match(calls[1].url, /\/items\?page=2&pageSize=20$/)
  page.switchTab({ currentTarget: { dataset: { tab: '1' } } })
  assert.match(calls[2].url, /type=lost/)
  calls[2].success({ statusCode: 200, data: { items: [{ id: 99, type: 'lost' }], total: 1 } })
  await settle()
  calls[1].success({ statusCode: 200, data: {
    items: Array.from({ length: 5 }, (_, index) => ({ id: index + 21, type: 'found' })), total: 25
  } })
  await more

  assert.deepEqual(page.data.items.map(item => item.id), [99])
  assert.equal(page.data.hasMore, false)
  assert.equal(page.data.total, 1)
})

test('discovery search action sends the entered keyword with active filters', async () => {
  const { calls } = setup()
  const page = await loadPage('index')

  page.setData({ currentTab: 1, currentCategory: '电子产品' })
  page.onSearchInput({ detail: { value: '耳机' } })
  const request = page.onSearchConfirm()
  assert.equal(calls.length, 1)
  const url = new URL(calls[0].url)
  assert.equal(url.searchParams.get('type'), 'lost')
  assert.equal(url.searchParams.get('category'), '电子产品')
  assert.equal(url.searchParams.get('keyword'), '耳机')
  calls[0].success({ statusCode: 200, data: { items: [{ id: 4, title: '耳机' }], total: 1 } })
  await request
  assert.deepEqual(page.data.filteredList.map(item => item.id), [4])
})

test('discovery pagination keeps the submitted keyword until a new search is confirmed', async () => {
  const { calls } = setup()
  const page = await loadPage('index')

  page.onSearchInput({ detail: { value: '耳机' } })
  const first = page.onSearchConfirm()
  calls[0].success({ statusCode: 200, data: {
    items: Array.from({ length: 20 }, (_, index) => ({ id: index + 1 })), total: 25
  } })
  await first

  page.onSearchInput({ detail: { value: '书包' } })
  const more = page.loadMore()
  assert.equal(new URL(calls[1].url).searchParams.get('keyword'), '耳机')
  calls[1].success({ statusCode: 200, data: { items: [{ id: 21 }], total: 21 } })
  await more

  const second = page.onSearchConfirm()
  assert.equal(new URL(calls[2].url).searchParams.get('keyword'), '书包')
  calls[2].success({ statusCode: 200, data: { items: [{ id: 90 }], total: 1 } })
  await second
  assert.deepEqual(page.data.items.map(item => item.id), [90])
})

test('failed discovery image shows a fallback only for the matching current asset', async () => {
  setup()
  const page = await loadPage('index')
  const items = [
    { id: 1, imageList: ['https://example.test/first.jpg'] },
    { id: 2, imageList: ['https://example.test/second.jpg'] }
  ]
  page.setData({ items, filteredList: items })
  page.onItemImageError({ currentTarget: { dataset: { id: 1, src: 'https://example.test/old.jpg' } } })
  assert.equal(page.data.filteredList[0].imageLoadFailed, undefined)
  page.onItemImageError({ currentTarget: { dataset: { id: 1, src: 'https://example.test/first.jpg' } } })
  assert.equal(page.data.filteredList[0].imageLoadFailed, true)
  assert.equal(page.data.filteredList[1].imageLoadFailed, undefined)
  assert.equal(page.data.items[0].imageLoadFailed, true)
})

test('failed detail image does not hide other images or a newer asset', async () => {
  setup()
  const page = await loadPage('detail')
  page.setData({ item: { imageList: ['https://example.test/first.jpg', 'https://example.test/second.jpg'] } })
  page.onDetailImageError({ currentTarget: { dataset: { index: 0, src: 'https://example.test/old.jpg' } } })
  assert.deepEqual(page.data.failedImageIndexes, {})
  page.onDetailImageError({ currentTarget: { dataset: { index: 0, src: 'https://example.test/first.jpg' } } })
  assert.deepEqual(page.data.failedImageIndexes, { 0: true })
  assert.equal(page.data.failedImageIndexes[1], undefined)
})

test('local HTTP item preview recovers after the simulator rejects a direct image URL', async () => {
  const { calls } = setup()
  const writes = []
  wx.env = { USER_DATA_PATH: 'wxfile://usr' }
  wx.getFileSystemManager = () => ({ writeFile: options => writes.push(options) })
  wx.request = options => calls.push(options)
  const page = await loadPage('index')
  const src = 'http://localhost:8080/api/assets/99103/content'
  page.setData({ items: [{ id: 1, imageList: [src] }], filteredList: [{ id: 1, imageList: [src] }] })

  page.onItemImageError({ currentTarget: { dataset: { id: 1, src } } })
  assert.equal(page.data.filteredList[0].imageLoadFailed, true)
  assert.equal(calls.length, 1)
  calls[0].success({ statusCode: 200, header: { 'content-type': 'image/png' }, data: new Uint8Array([1, 2]).buffer })
  writes[0].success()
  await settle()

  assert.equal(page.data.filteredList[0].imageLoadFailed, false)
  assert.equal(page.data.filteredList[0].imageList[0], 'wxfile://usr/lostp-item-preview-99103.png')
  assert.equal(page.data.items[0].imageList[0], page.data.filteredList[0].imageList[0])
})

test('my posts filter requests its own server page instead of filtering the first 20 locally', async () => {
  const { calls } = setup()
  const page = await loadPage('my-publish')

  page.onShow()
  assert.match(calls[0].url, /\/items\/my\?page=1&pageSize=20$/)
  calls[0].success({ statusCode: 200, data: { items: [{ id: 1, status: 'active' }], total: 35 } })
  await settle()
  assert.equal(page.data.hasMore, true)

  page.setTab({ currentTarget: { dataset: { tab: 'resolved' } } })
  assert.match(calls[1].url, /\/items\/my\?page=1&pageSize=20&status=resolved$/)
  calls[1].success({ statusCode: 200, data: { items: [{ id: 30, status: 'resolved' }], total: 1 } })
  await settle()
  assert.deepEqual(page.data.filteredList.map(item => item.id), [30])
  assert.equal(page.data.hasMore, false)
})

test('empty my-posts actions lead to publishing or reset the active status filter', async () => {
  const { calls } = setup()
  let destination = ''
  wx.switchTab = options => { destination = options.url }
  const page = await loadPage('my-publish')
  page.goPublish()
  assert.equal(destination, '/pages/publish/publish')

  page.setData({ currentTab: 'resolved' })
  page.showAll()
  assert.equal(page.data.currentTab, 'all')
  assert.match(calls[0].url, /\/items\/my\?page=1&pageSize=20$/)
  calls[0].success({ statusCode: 200, data: { items: [], total: 0 } })
  await settle()
  page.showAll()
  assert.equal(calls.length, 1)
})

test('resolved profile statistic opens the resolved server filter', async () => {
  const { calls } = setup()
  const profile = await loadPage('mine')
  let destination = ''
  wx.navigateTo = options => { destination = options.url }
  profile.goToResolved()
  assert.equal(destination, '/pages/my-publish/my-publish?status=resolved')

  const posts = await loadPage('my-publish')
  posts.onLoad({ status: 'resolved' })
  posts.onShow()
  assert.equal(posts.data.currentTab, 'resolved')
  assert.match(calls[0].url, /\/items\/my\?page=1&pageSize=20&status=resolved$/)
  calls[0].success({ statusCode: 200, data: { items: [], total: 0 } })
  await settle()
})

test('my posts show an immediately expired status and a timely renewal action', async () => {
  const { calls } = setup()
  const page = await loadPage('my-publish')
  const now = Date.now()
  page.onShow()
  calls[0].success({ statusCode: 200, data: { items: [
    { id: 1, status: 'active', expireAt: new Date(now - 60000).toISOString() },
    { id: 2, status: 'active', expireAt: new Date(now + 86400000).toISOString() },
    { id: 3, status: 'active', expireAt: new Date(now + 5 * 86400000).toISOString() },
    { id: 4, status: 'resolved', expireAt: new Date(now - 60000).toISOString() }
  ], total: 4 } })
  await settle()

  assert.deepEqual(page.data.publishList.map(item => item.displayStatus),
    ['expired', 'active', 'active', 'resolved'])
  assert.deepEqual(page.data.publishList.map(item => item.canRenew),
    [true, true, false, false])
})

test('my posts open active items directly for editing but not expired or resolved posts', async () => {
  const { app } = setup()
  let destination = ''
  wx.switchTab = options => { destination = options.url }
  const page = await loadPage('my-publish')
  page.setData({ loading: false, publishList: [
    { id: 1, displayStatus: 'active' },
    { id: 2, displayStatus: 'expired' },
    { id: 3, displayStatus: 'resolved' }
  ] })
  const event = id => ({ currentTarget: { dataset: { id } } })
  page.editItem(event(2))
  page.editItem(event(3))
  assert.equal(destination, '')
  assert.equal(app.globalData.editItemId, undefined)
  page.editItem(event(1))
  assert.equal(destination, '/pages/publish/publish')
  assert.equal(app.globalData.editItemId, 1)
})

test('my posts link processing items to their own received applications', async () => {
  setup()
  let destination = ''
  wx.navigateTo = options => { destination = options.url }
  const page = await loadPage('my-publish')
  page.setData({ loading: false, publishList: [
    { id: 1, displayStatus: 'active' },
    { id: 2, displayStatus: 'processing' }
  ] })
  const event = id => ({ currentTarget: { dataset: { id } } })
  page.goApplications(event(1))
  assert.equal(destination, '')
  page.goApplications(event(2))
  assert.equal(destination, '/pages/applications/applications?itemId=2')
})

test('my posts prevent duplicate renewals and unlock after failure or cancellation', async () => {
  const { calls } = setup()
  let confirmation
  let modalCount = 0
  wx.showModal = options => { confirmation = options; modalCount += 1 }
  wx.showToast = () => {}
  const page = await loadPage('my-publish')
  page.setData({ loading: false, publishList: [{ id: 3, canRenew: true }] })
  const event = { currentTarget: { dataset: { id: 3 } } }

  page.renewItem(event)
  page.renewItem(event)
  assert.equal(modalCount, 1)
  confirmation.success({ confirm: true })
  assert.match(calls[0].url, /\/items\/3\/renew$/)
  page.deleteItem(event)
  assert.equal(calls.length, 1)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.handlingId, null)

  page.deleteItem(event)
  assert.equal(modalCount, 2)
  confirmation.success({ confirm: false })
  assert.equal(page.data.handlingId, null)
})

test('profile counts use server totals rather than the first page length', async () => {
  const { calls } = setup()
  const page = await loadPage('mine')

  page.loadMyItems()
  calls[0].success({ statusCode: 200, data: {
    items: [{ id: 1, status: 'active', createdAt: new Date().toISOString() }],
    total: 35, resolvedCount: 12
  } })
  await settle()

  assert.equal(page.data.publishCount, 35)
  assert.equal(page.data.resolvedCount, 12)
})

test('profile distinguishes pending and rejected campus certification', async () => {
  const { calls, app } = setup()
  const page = await loadPage('mine')
  page.loadUserInfo()
  calls[0].success({ statusCode: 200, data: {
    id: 7, status: 'unauthorized', role: 'user', certificationStatus: 'pending'
  } })
  await settle()
  assert.equal(page.data.certificationLabel, '资料正在审核')
  assert.equal(page.data.certificationActionLabel, '审核中')
  assert.equal(page.data.certificationStateClass, 'pending')
  assert.equal(app.globalData.isAuthenticated, false)

  page.loadUserInfo()
  calls[1].success({ statusCode: 200, data: {
    id: 7, status: 'unauthorized', role: 'user', certificationStatus: 'rejected'
  } })
  await settle()
  assert.equal(page.data.certificationLabel, '认证未通过')
  assert.equal(page.data.certificationActionLabel, '重新提交')
})

test('nickname editor validates input, sends once and keeps the draft after failure', async () => {
  const { calls } = setup()
  wx.showToast = () => {}
  const page = await loadPage('mine')
  page.setData({ user: { nickname: '旧昵称' } })
  page.editProfile()
  assert.equal(page.data.profileEditorOpen, true)
  page.onProfileDraft({ detail: { value: '   ' } })
  page.saveProfile()
  assert.equal(calls.length, 0)
  assert.match(page.data.profileError, /1 到 50 字/)

  page.onProfileDraft({ detail: { value: '联系 138-0000-0000' } })
  page.saveProfile()
  assert.equal(calls.length, 0)
  assert.match(page.data.profileError, /电话号码/)

  page.onProfileDraft({ detail: { value: ' 新昵称 ' } })
  page.saveProfile()
  page.saveProfile()
  assert.equal(calls.length, 1)
  assert.deepEqual(calls[0].data, { nickname: '新昵称' })
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.profileEditorOpen, true)
  assert.equal(page.data.profileDraft, ' 新昵称 ')
  assert.equal(page.data.profileSaving, false)
  assert.ok(page.data.profileError)

  page.saveProfile()
  assert.equal(calls.length, 2)
  calls[1].success({ statusCode: 200, data: { success: true } })
  await settle()
  assert.equal(page.data.profileEditorOpen, false)
  assert.equal(calls.length, 3)
  assert.match(calls[2].url, /\/auth\/user$/)
})

test('clearing cache removes old identity and ignores requests from the previous session', async () => {
  const { calls, app } = setup()
  let token = 'old-token'
  let confirmation
  let loginCount = 0
  wx.getStorageSync = () => token
  wx.clearStorageSync = () => { token = '' }
  wx.showModal = options => { confirmation = options }
  wx.showToast = () => {}
  app.login = () => { loginCount += 1; return Promise.reject(new Error('微信登录失败')) }
  const page = await loadPage('mine')
  page.loadUserInfo()
  page.loadUnreadCount()
  page.loadMyItems()
  assert.equal(calls.length, 3)

  page.clearCache()
  confirmation.success({ confirm: true })
  assert.equal(token, '')
  assert.equal(app.globalData.userId, '')
  assert.equal(app.globalData.isAuthenticated, false)
  assert.equal(page.data.unreadCount, null)
  calls[0].success({ statusCode: 401, data: {} })
  calls[1].success({ statusCode: 200, data: { count: 9 } })
  calls[2].success({ statusCode: 200, data: { items: [{ id: 1 }], total: 1 } })
  await settle()
  assert.equal(loginCount, 1)
  assert.equal(page.data.unreadCount, null)
  assert.deepEqual(page.data.myItems, [])
  assert.match(page.data.error, /微信登录失败/)
  assert.equal(app.globalData.loginPromise, null)
})

test('successful re-login after clearing cache refreshes profile and counts', async () => {
  const { calls, app } = setup()
  let token = 'old-token'
  let confirmation
  wx.getStorageSync = () => token
  wx.clearStorageSync = () => { token = '' }
  wx.showModal = options => { confirmation = options }
  wx.showToast = () => {}
  app.login = () => { token = 'new-token'; return Promise.resolve() }
  const page = await loadPage('mine')

  page.clearCache()
  confirmation.success({ confirm: true })
  await settle()
  assert.equal(calls.length, 3)
  assert.ok(calls.every(call => call.header.Authorization === 'Bearer new-token'))
  calls[0].success({ statusCode: 200, data: {
    id: 7, status: 'authorized', role: 'user', certificationStatus: 'authorized', nickname: '新用户'
  } })
  calls[1].success({ statusCode: 200, data: { count: 2 } })
  calls[2].success({ statusCode: 200, data: { items: [], total: 0, resolvedCount: 0 } })
  await settle()
  assert.equal(page.data.user.nickname, '新用户')
  assert.equal(page.data.isAuthenticated, true)
  assert.equal(page.data.unreadCount, 2)
  assert.equal(page.data.publishCount, 0)
  assert.equal(page.data.error, '')
})

test('temporary profile network failure keeps the last confirmed global identity', async () => {
  const { calls, app } = setup()
  const page = await loadPage('mine')
  page.loadUserInfo()
  calls[0].fail(new Error('offline'))
  await settle()

  assert.equal(page.data.isLoading, false)
  assert.match(page.data.error, /连接服务失败/)
  assert.equal(app.globalData.userId, 7)
  assert.equal(app.globalData.isAuthenticated, true)
})

test('profile ignores an older identity response after a newer refresh', async () => {
  const { calls, app } = setup()
  const page = await loadPage('mine')
  page.loadUserInfo()
  page.loadUserInfo()
  calls[1].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user', nickname: '新昵称' } })
  await settle()
  calls[0].success({ statusCode: 200, data: { id: 7, status: 'unauthorized', role: 'user', nickname: '旧昵称' } })
  await settle()

  assert.equal(page.data.user.nickname, '新昵称')
  assert.equal(app.globalData.isAuthenticated, true)
})

test('profile separates unread private chats from system notifications', async () => {
  const { calls } = setup()
  const page = await loadPage('mine')
  page.loadUnreadCount()
  assert.match(calls[0].url, /\/messages\/count$/)
  calls[0].success({ statusCode: 200, data: {
    count: 5, notificationCount: 2, conversationCount: 3
  } })
  await settle()
  assert.equal(page.data.unreadCount, 5)
  assert.equal(page.data.notificationUnreadCount, 2)
  assert.equal(page.data.conversationUnreadCount, 3)
})

test('message center shows chat unread count without blocking notification loading', async () => {
  const { calls } = setup()
  const page = await loadPage('messages')
  page.onShow()
  assert.match(calls[0].url, /\/messages\?page=1&pageSize=20$/)
  assert.match(calls[1].url, /\/messages\/count$/)
  calls[1].success({ statusCode: 200, data: {
    count: 3, notificationCount: 0, conversationCount: 3
  } })
  calls[0].success({ statusCode: 200, data: { messages: [], total: 0 } })
  await settle()
  assert.deepEqual(page.data.messages, [])
  assert.equal(page.data.conversationUnreadCount, 3)
  assert.equal(page.data.error, '')
})

test('notifications can load beyond the first 20 without losing earlier messages', async () => {
  const { calls } = setup()
  const page = await loadPage('messages')

  page.loadMessages()
  assert.match(calls[0].url, /\/messages\?page=1&pageSize=20$/)
  calls[0].success({ statusCode: 200, data: {
    messages: Array.from({ length: 20 }, (_, index) => ({ id: index + 1, isRead: false })), total: 21
  } })
  await settle()
  assert.equal(page.data.hasMore, true)

  page.loadMore()
  assert.match(calls[1].url, /\/messages\?page=2&pageSize=20$/)
  calls[1].success({ statusCode: 200, data: { messages: [{ id: 21, isRead: false }], total: 21 } })
  await settle()
  assert.equal(page.data.messages.length, 21)
  assert.equal(page.data.hasMore, false)
})

test('mark all notifications read affects only the visible snapshot and sends once', async () => {
  const { calls } = setup()
  const toasts = []
  wx.showToast = options => toasts.push(options)
  const page = await loadPage('messages')
  page.messagesRequestId = 1
  page.setData({ isLoading: false, messages: [{ id: 1, isRead: false }] })

  const pending = page.markAllRead()
  page.markAllRead()
  assert.equal(calls.length, 1)
  assert.deepEqual(calls[0].data, { maxId: 1 })
  assert.equal(page.data.markingAll, true)
  page.setData({ messages: [...page.data.messages, { id: 2, isRead: false }] })
  calls[0].success({ statusCode: 200, data: { success: true } })
  await pending

  assert.deepEqual(page.data.messages.map(message => message.isRead), [true, false])
  assert.equal(page.data.markingAll, false)
  assert.equal(toasts.length, 1)
})

test('mark all uses the largest loaded notification id and skips empty lists', async () => {
  const { calls } = setup()
  wx.showToast = () => {}
  const page = await loadPage('messages')
  page.messagesRequestId = 1
  page.setData({ isLoading: false, messages: [{ id: 1, isRead: false }, { id: 3, isRead: false }] })
  const pending = page.markAllRead()
  assert.deepEqual(calls[0].data, { maxId: 3 })
  calls[0].success({ statusCode: 200, data: { success: true } })
  await pending
  await settle()

  const beforeEmpty = calls.filter(call => /\/messages\/read-all$/.test(call.url)).length
  const empty = await loadPage('messages')
  empty.setData({ isLoading: false, messages: [] })
  await empty.markAllRead()
  assert.equal(calls.filter(call => /\/messages\/read-all$/.test(call.url)).length, beforeEmpty)
})

test('old notification read callbacks cannot roll back a newer all-read action', async () => {
  const { calls } = setup()
  wx.showToast = () => {}
  const page = await loadPage('messages')
  page.messagesRequestId = 1
  page.setData({ isLoading: false, messages: [{ id: 1, isRead: false }] })

  page.markAsRead(1)
  const allRead = page.markAllRead()
  calls[1].success({ statusCode: 200, data: { success: true } })
  await allRead
  calls[0].fail(new Error('offline'))
  await settle()

  assert.equal(page.data.messages[0].isRead, true)
})

test('an old mark-all response cannot overwrite a refreshed notification list', async () => {
  const { calls } = setup()
  wx.showToast = () => {}
  const page = await loadPage('messages')
  page.messagesRequestId = 1
  page.setData({ isLoading: false, messages: [{ id: 1, isRead: false }] })

  const allRead = page.markAllRead()
  const reload = page.loadMessages()
  calls[1].success({ statusCode: 200, data: { messages: [{ id: 2, isRead: false }], total: 1 } })
  await reload
  calls[0].success({ statusCode: 200, data: { success: true } })
  await allRead

  assert.deepEqual(page.data.messages.map(message => message.id), [2])
  assert.equal(page.data.messages[0].isRead, false)
  assert.equal(page.data.markingAll, false)
})

test('publish ignores repeated taps while submitting and can retry after a failure', async () => {
  const { calls } = setup()
  globalThis.wx.showLoading = () => {}
  globalThis.wx.hideLoading = () => {}
  globalThis.wx.showToast = () => {}
  const page = await loadPage('publish')
  page.setData({ formData: { title: '蓝色水杯', location: '图书馆', description: '杯盖有划痕' } })

  page.submitForm()
  page.submitForm()
  assert.equal(calls.length, 1)
  assert.equal(page.data.submitting, true)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.submitting, false)
  assert.match(page.data.formError, /连接服务失败/)
  assert.equal(page.data.formData.title, '蓝色水杯')

  page.onInput({ currentTarget: { dataset: { field: 'title' } }, detail: { value: '蓝色保温杯' } })
  assert.equal(page.data.formError, '')
  page.submitForm()
  assert.equal(calls.length, 2)
  calls[1].fail(new Error('offline'))
  await settle()
})

test('publish locks form edits during submission and unlocks them after failure', async () => {
  const { calls } = setup()
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = () => {}
  const page = await loadPage('publish')
  page.setData({ formData: { title: '雨伞', location: '图书馆', description: '黑色折叠伞' } })
  page.submitForm()
  assert.equal(page.data.submitting, true)
  page.onInput({ currentTarget: { dataset: { field: 'title' } }, detail: { value: '新标题' } })
  page.onTagsInput({ detail: { value: '新标签' } })
  page.selectCategory({ currentTarget: { dataset: { category: '电子产品' } } })
  page.switchType()
  assert.equal(page.data.formData.title, '雨伞')
  assert.equal(page.data.tagsInput, '')
  assert.equal(page.data.selectedCategory, '其他物品')
  assert.equal(page.data.type, 'lost')

  calls[0].fail(new Error('offline'))
  await settle()
  page.onInput({ currentTarget: { dataset: { field: 'title' } }, detail: { value: '新标题' } })
  assert.equal(page.data.formData.title, '新标题')
})

test('publish limits generated tags and explains invalid fields before sending', async () => {
  const { calls } = setup()
  const toasts = []
  const scrolls = []
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = options => { toasts.push(options.title) }
  wx.pageScrollTo = options => { scrolls.push(options) }
  const page = await loadPage('publish')
  const keywords = ['耳机', '手机', '钱包', '钥匙', '学生证', '校园卡', '电脑', '书籍', '雨伞', '充电宝', '水杯', '书包', '眼镜', '手表', '充电器', '数据线']
  page.setData({ formData: { title: '失物', location: '北楼', description: keywords.join('、') } })
  page.submitForm()
  assert.equal(calls.length, 1)
  assert.equal(calls[0].data.tags.length, 10)
  calls[0].fail(new Error('offline'))
  await settle()

  page.setData({ tagsInput: Array.from({ length: 11 }, (_, i) => `标签${i}`).join('、') })
  page.submitForm()
  assert.equal(calls.length, 1)
  assert.match(page.data.formError, /标签最多 10 个/)
  assert.equal(toasts.at(-1), '请检查表单')
  assert.ok(scrolls.at(-1).scrollTop > 1000)

  page.setData({ tagsInput: '甲'.repeat(31) })
  page.submitForm()
  assert.equal(calls.length, 1)
  assert.match(page.data.formError, /每个最多 30 字/)

  const maxTags = Array.from({ length: 10 }, (_, index) => `标签${index}`.padEnd(30, '甲'))
  page.setData({ tagsInput: maxTags.join('、') })
  page.submitForm()
  assert.equal(calls.length, 2)
  assert.deepEqual(calls[1].data.tags, maxTags)
  calls[1].fail(new Error('offline'))
  await settle()

  page.setData({ tagsInput: '', formData: { title: '甲'.repeat(101), location: '北楼', description: '黑色' } })
  page.submitForm()
  assert.equal(calls.length, 2)
  assert.match(page.data.formError, /物品名称最多 100 字/)

  page.setData({ formData: { title: '水杯', location: '联系 138-0000-0000', description: '黑色' } })
  page.submitForm()
  assert.equal(calls.length, 2)
  assert.match(page.data.formError, /请勿填写电话/)
})

test('edit load failure stays in edit mode and can retry without publishing a new item', async () => {
  const { calls } = setup()
  wx.setNavigationBarTitle = () => {}
  const page = await loadPage('publish')

  page.activateEdit(17)
  assert.match(calls[0].url, /\/items\/17$/)
  calls[0].fail(new Error('offline'))
  await settle()
  assert.equal(page.data.editMode, true)
  assert.equal(page.data.editId, 17)
  assert.match(page.data.editLoadError, /连接服务失败/)
  page.submitForm()
  assert.equal(calls.length, 1)

  page.retryEdit()
  assert.match(calls[1].url, /\/items\/17$/)
  calls[1].success({ statusCode: 200, data: {
    id: 17, type: 'found', title: '黑色耳机', description: '盒盖有划痕',
    locationName: '教学楼', category: '电子产品', images: '[42]', tags: '["黑色"]'
  } })
  await settle()
  assert.equal(page.data.editLoadError, '')
  assert.equal(page.data.formData.title, '黑色耳机')
  assert.deepEqual(page.data.imageAssets.map(asset => asset.assetId), ['42'])
  assert.equal(page.data.tagsInput, '黑色')
})

test('older edit response cannot replace a newer item in the persistent publish tab', async () => {
  const { calls } = setup()
  wx.setNavigationBarTitle = () => {}
  const page = await loadPage('publish')
  page.activateEdit(1)
  page.activateEdit(2)
  calls[1].success({ statusCode: 200, data: {
    id: 2, title: '新物品', description: '新描述', locationName: '北楼', images: '[]', tags: '[]'
  } })
  await settle()
  calls[0].success({ statusCode: 200, data: {
    id: 1, title: '旧物品', description: '旧描述', locationName: '南楼', images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.editId, 2)
  assert.equal(page.data.formData.title, '新物品')
})

test('editing a legacy post preserves unmanaged image records unless photos change', async () => {
  const { calls } = setup()
  wx.setNavigationBarTitle = () => {}
  wx.showLoading = () => {}
  const page = await loadPage('publish')
  page.activateEdit(17)
  calls[0].success({ statusCode: 200, data: {
    id: 17, type: 'found', title: '耳机', description: '黑色耳机', locationName: '北楼',
    images: '[42]', legacyImagesPresent: true, tags: '[]'
  } })
  await settle()
  assert.deepEqual(page.data.imageAssets.map(asset => asset.assetId), ['42'])
  assert.equal(page.data.hasLegacyImages, true)

  page.submitForm()
  assert.match(calls[1].url, /\/items\/17$/)
  assert.equal(calls[1].method, 'PUT')
  assert.equal(Object.hasOwn(calls[1].data, 'imageAssetIds'), false)
})

test('deliberately deleting an edit photo sends the managed replacement list', async () => {
  const { calls } = setup()
  wx.setNavigationBarTitle = () => {}
  wx.showLoading = () => {}
  const page = await loadPage('publish')
  page.activateEdit(17)
  calls[0].success({ statusCode: 200, data: {
    id: 17, type: 'lost', title: '水杯', description: '蓝色水杯', locationName: '南楼',
    images: '["42"]', tags: '[]'
  } })
  await settle()

  page.deleteImage({ currentTarget: { dataset: { index: 0 } } })
  assert.equal(page.data.imagesTouched, true)
  page.submitForm()
  assert.deepEqual(calls[1].data.imageAssetIds, [])
})

test('a late upload cannot attach its image to a different edit session', async () => {
  const { calls } = setup()
  let actionSheet
  let mediaPicker
  let upload
  wx.getStorageSync = () => 'signed-token'
  wx.setNavigationBarTitle = () => {}
  wx.showActionSheet = options => { actionSheet = options }
  wx.chooseMedia = options => { mediaPicker = options }
  wx.uploadFile = options => { upload = options }
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  const page = await loadPage('publish')

  page.chooseImage()
  actionSheet.success({ tapIndex: 1 })
  mediaPicker.success({ tempFiles: [{ tempFilePath: 'selected-photo.jpg' }] })
  assert.ok(upload)
  page.activateEdit(17)
  upload.success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 9, url: '/api/assets/9/content' }) })
  await settle()
  assert.deepEqual(page.data.imageAssets, [])
  assert.equal(page.data.editId, 17)
  assert.match(calls[0].url, /\/items\/17$/)
})

test('a late local preview cannot rewrite a different publish form', async () => {
  const { calls } = setup()
  const writes = []
  wx.env = { USER_DATA_PATH: 'wxfile://usr' }
  wx.getFileSystemManager = () => ({ writeFile: options => writes.push(options) })
  wx.request = options => calls.push(options)
  const page = await loadPage('publish')
  const src = 'http://localhost:8080/api/assets/99104/content'
  page.formRevision = 1
  page.setData({ imageAssets: [{ assetId: '99104', url: src }] })
  page.onImagePreviewError({ currentTarget: { dataset: { assetId: '99104', src } } })
  assert.equal(page.data.imageAssets[0].previewFailed, true)

  page.formRevision = 2
  page.setData({ imageAssets: [{ assetId: '99104', url: src, previewFailed: false }] })
  calls[0].success({ statusCode: 200, header: { 'content-type': 'image/jpeg' }, data: new Uint8Array([1]).buffer })
  writes[0].success()
  await settle()
  assert.equal(page.data.imageAssets[0].url, src)
  assert.equal(page.data.imageAssets[0].previewFailed, false)
})

test('multi-image picker is single-flight and keeps only valid successful uploads', async () => {
  setup()
  wx.getStorageSync = () => 'signed-token'
  const sheets = []
  const pickers = []
  const uploads = []
  const feedback = []
  wx.showActionSheet = options => sheets.push(options)
  wx.chooseMedia = options => pickers.push(options)
  wx.uploadFile = options => uploads.push(options)
  wx.showLoading = () => feedback.push('loading')
  wx.hideLoading = () => feedback.push('hide')
  wx.showToast = options => feedback.push(options.title)
  const page = await loadPage('publish')

  page.chooseImage()
  page.chooseImage()
  assert.equal(sheets.length, 1)
  assert.equal(page.data.imageUploading, true)
  sheets[0].fail()
  assert.equal(page.data.imageUploading, false)

  page.chooseImage()
  sheets[1].success({ tapIndex: 1 })
  pickers[0].fail()
  assert.equal(page.data.imageUploading, false)

  page.chooseImage()
  sheets[2].success({ tapIndex: 1 })
  pickers[1].success({ tempFiles: [
    { tempFilePath: 'first.jpg' }, { tempFilePath: 'second.jpg' }
  ] })
  assert.equal(uploads.length, 2)
  uploads[0].success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 31 }) })
  uploads[1].success({ statusCode: 200, data: JSON.stringify({ success: true, assetId: 'bad-id' }) })
  await settle()
  assert.deepEqual(page.data.imageAssets.map(asset => asset.assetId), ['31'])
  assert.equal(page.data.imageUploading, false)
  assert.ok(feedback.indexOf('hide') < feedback.indexOf('部分图片上传失败'))
})

test('a late publish response cannot reset a different item being edited', async () => {
  const { calls } = setup()
  let switched = false
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = () => {}
  wx.setNavigationBarTitle = () => {}
  wx.switchTab = () => { switched = true }
  const page = await loadPage('publish')
  page.setData({ formData: { title: '雨伞', location: '图书馆', description: '黑色折叠伞' } })
  page.submitForm()
  assert.match(calls[0].url, /\/items$/)
  page.activateEdit(17)
  calls[0].success({ statusCode: 200, data: { success: true } })
  await settle()
  assert.equal(page.data.editMode, true)
  assert.equal(page.data.editId, 17)
  assert.equal(switched, false)
})

test('AI recognition requires consent and sends only the selected item asset ID', async () => {
  const { calls } = setup()
  let confirmation
  globalThis.wx.showModal = options => { confirmation = options }
  globalThis.wx.showLoading = () => {}
  globalThis.wx.hideLoading = () => {}
  globalThis.wx.showToast = () => {}
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42', url: 'https://example.invalid/item.jpg' }] })

  page.aiRecognize()
  assert.equal(calls.length, 0)
  assert.match(confirmation.content, /通义千问（阿里云百炼）/)
  confirmation.success({ confirm: true })
  assert.equal(calls.length, 1)
  assert.match(calls[0].url, /\/ai\/recognize$/)
  assert.deepEqual(calls[0].data, { assetId: '42' })

  page.deleteImage({ currentTarget: { dataset: { index: 0 } } })
  assert.equal(page.data.imageAssets.length, 1)
  calls[0].success({ statusCode: 200, data: {
    success: true, title: '雨伞', description: '黑色折叠伞', category: '生活用品'
  } })
  await settle()
  assert.equal(page.data.formData.title, '雨伞')
  assert.equal(page.data.selectedCategory, '生活用品')
  assert.equal(page.data.aiLoading, false)
})

test('AI consent dialog failure is visible, does not transmit and leaves the draft intact', async () => {
  for (const synchronous of [false, true]) {
    const { calls } = setup()
    let confirmation
    wx.showModal = options => {
      if (synchronous) throw new Error('private platform diagnostic')
      confirmation = options
    }
    const page = await loadPage('publish')
    const draft = { title: '自己的标题', description: '未保存的描述', location: '图书馆' }
    const photos = [{ assetId: '42' }]
    page.setData({ imageAssets: photos, formData: draft, tagsInput: '绿色' })
    assert.doesNotThrow(() => page.aiRecognize())
    if (!synchronous) confirmation.fail({ errMsg: 'private platform diagnostic' })
    assert.match(page.data.aiError, /无法打开.*确认/)
    assert.match(page.data.aiError, /未向通义千问（阿里云百炼）发送/)
    assert.doesNotMatch(page.data.aiError, /private/)
    assert.equal(page.data.aiConfirming, false)
    assert.equal(page.data.aiLoading, false)
    assert.equal(calls.length, 0)
    assert.deepEqual(page.data.formData, draft)
    assert.deepEqual(page.data.imageAssets, photos)
    assert.equal(page.data.tagsInput, '绿色')
  }
})

test('AI consent can be retried after cancellation or failure, but only one dialog stays pending', async () => {
  const { calls } = setup()
  const confirmations = []
  wx.showModal = options => confirmations.push(options)
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  page.aiRecognize()
  assert.equal(confirmations.length, 1)
  assert.equal(page.data.aiConfirming, true)
  confirmations[0].success({ confirm: false })
  assert.equal(page.data.aiConfirming, false)
  page.aiRecognize()
  confirmations[1].fail({ errMsg: 'platform timeout' })
  page.aiRecognize()
  assert.equal(confirmations.length, 3)
  assert.equal(calls.length, 0)
})

test('a consent callback is single-use even after the first AI request has completed', async () => {
  const { calls } = setup()
  let confirmation
  wx.showModal = options => { confirmation = options }
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = () => {}
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  confirmation.success({ confirm: true })
  calls[0].success({ statusCode: 200, data: {
    success: true, title: '水杯', description: '蓝色水杯', category: '生活用品'
  } })
  await settle()
  confirmation.success({ confirm: true })
  confirmation.fail({ errMsg: 'late failure' })
  assert.equal(calls.length, 1)
  assert.equal(page.data.aiError, '')
  assert.match(page.data.aiNotice, /识别成功/)
})

test('late consent dialog failure cannot replace a newer form or dismiss its pending confirmation', async () => {
  const { calls } = setup()
  const confirmations = []
  wx.showModal = options => confirmations.push(options)
  wx.setNavigationBarTitle = () => {}
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  page.resetForm()
  page.setData({ imageAssets: [{ assetId: '43' }] })
  page.aiRecognize()
  confirmations[0].fail({ errMsg: 'old timeout' })
  assert.equal(page.data.aiError, '')
  assert.equal(page.data.aiConfirming, true)
  confirmations[0].success({ confirm: true })
  assert.equal(calls.length, 0)
  confirmations[1].success({ confirm: false })
  assert.equal(page.data.aiConfirming, false)
})

test('AI completion dismisses loading before feedback and keeps its result visible on the page', async () => {
  for (const successful of [true, false]) {
    const { calls } = setup()
    let overlay = ''
    const events = []
    wx.showModal = options => options.success({ confirm: true })
    wx.showLoading = () => { overlay = 'loading' }
    wx.hideLoading = () => { overlay = ''; events.push('hide') }
    wx.showToast = options => { overlay = options.title; events.push('toast') }
    const page = await loadPage('publish')
    page.setData({ imageAssets: [{ assetId: '42' }] })
    page.aiRecognize()
    if (successful) calls[0].success({ statusCode: 200, data: {
      success: true, title: '雨伞', description: '黑色折叠伞', category: '生活用品'
    } })
    else calls[0].success({ statusCode: 502, data: { message: 'AI 识图失败，请稍后重试或手动填写' } })
    await settle()
    assert.deepEqual(events, ['hide', 'toast'])
    assert.ok(overlay, 'feedback must not be erased by hideLoading')
    assert.equal(page.data.aiLoading, false)
    assert.ok(successful ? page.data.aiNotice : page.data.aiError)
  }
})

test('AI failure retains the draft and image and retries only after another explicit consent', async () => {
  const { calls } = setup()
  const confirmations = []
  wx.showModal = options => confirmations.push(options)
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = () => {}
  const page = await loadPage('publish')
  const draft = { title: '自己的标题', description: '自己写的描述', location: '教学楼' }
  const imageAssets = [{ assetId: '42' }]
  page.setData({ imageAssets, formData: draft, tagsInput: '黑色' })
  page.aiRecognize()
  confirmations[0].success({ confirm: true })
  page.aiRecognize()
  assert.equal(confirmations.length, 1)
  calls[0].fail({ errMsg: 'request:fail timeout' })
  await settle()
  assert.match(page.data.aiError, /超时/)
  assert.equal(page.data.aiNotice, '')
  assert.deepEqual(page.data.formData, draft)
  assert.deepEqual(page.data.imageAssets, imageAssets)
  assert.equal(page.data.tagsInput, '黑色')
  assert.equal(calls.length, 1)
  page.aiRecognize()
  assert.equal(calls.length, 1)
  confirmations[1].success({ confirm: true })
  assert.equal(page.data.aiError, '')
  calls[1].success({ statusCode: 200, data: {
    success: true, title: '雨伞', description: '黑色折叠伞', category: '生活用品'
  } })
  await settle()
  assert.equal(page.data.formData.title, '雨伞')
  assert.equal(page.data.formData.location, '教学楼')
  assert.equal(page.data.tagsInput, '黑色')
  assert.match(page.data.aiNotice, /识别成功/)
})

test('AI error cannot contaminate a new draft or dismiss a newer recognition loading indicator', async () => {
  const { calls } = setup()
  let hidden = 0
  wx.showModal = options => options.success({ confirm: true })
  wx.showLoading = () => {}
  wx.hideLoading = () => { hidden += 1 }
  wx.showToast = () => {}
  wx.setNavigationBarTitle = () => {}
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  page.resetForm()
  page.setData({ imageAssets: [{ assetId: '43' }] })
  page.aiRecognize()
  calls[0].fail({ errMsg: 'request:fail timeout' })
  await settle()
  assert.equal(page.data.aiError, '')
  assert.equal(page.data.aiNotice, '')
  assert.equal(page.data.aiLoading, true)
  assert.equal(hidden, 0)
  calls[1].success({ statusCode: 429, data: { message: '今日 AI 识图次数已用完，请明天再试' } })
  await settle()
  assert.match(page.data.aiError, /次数已用完/)
  assert.equal(page.data.aiLoading, false)
  assert.equal(hidden, 1)
})

test('upstream AI busy feedback is preserved and is not labeled as the user daily limit', async () => {
  const { calls } = setup()
  wx.showModal = options => options.success({ confirm: true })
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = () => {}
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  calls[0].success({ statusCode: 502, data: {
    success: false, code: 'AI_PROVIDER_BUSY',
    message: '识图服务暂时不可用或繁忙，请稍后手动重试或手动填写'
  } })
  await settle()
  assert.match(page.data.aiError, /识图服务.*繁忙/)
  assert.doesNotMatch(page.data.aiError, /今日.*次数已用完/)
  assert.equal(page.data.aiLoading, false)
  assert.equal(calls.length, 1)
})

test('upstream quota words and HTTP 429 text cannot masquerade as the local daily quota', async () => {
  for (const message of [
    '识图服务的平台额度或账户配额暂不可用，请管理员核查；可继续手动填写。',
    '识图服务当前限制了请求（HTTP 429），请管理员核查平台状态。',
    '识图服务平台本周期次数受限，请管理员核查；可继续手动填写。'
  ]) {
    const { calls } = setup()
    wx.showModal = options => options.success({ confirm: true })
    wx.showLoading = () => {}
    wx.hideLoading = () => {}
    wx.showToast = () => {}
    const page = await loadPage('publish')
    page.setData({ imageAssets: [{ assetId: '42' }], 'formData.title': '保留的草稿' })
    page.aiRecognize()
    calls[0].success({ statusCode: 502, data: {
      success: false, code: 'AI_PROVIDER_QUOTA_EXCEEDED', message
    } })
    await settle()
    assert.equal(page.data.aiError, message)
    assert.equal(page.data.formData.title, '保留的草稿')
    assert.equal(page.data.imageAssets[0].assetId, '42')
    assert.equal(page.data.aiLoading, false)
    assert.equal(calls.length, 1)
  }
})

test('only the explicit local AI daily-limit reason triggers the daily quota guidance', async () => {
  for (const [code, expected] of [[undefined, '请求暂时受限，请稍后再试'],
    ['AI_DAILY_LIMIT_REACHED', '今日识别次数已用完，请明天再试，或继续手动填写。']]) {
    const { calls } = setup()
    wx.showModal = options => options.success({ confirm: true })
    wx.showLoading = () => {}
    wx.hideLoading = () => {}
    wx.showToast = () => {}
    const page = await loadPage('publish')
    page.setData({ imageAssets: [{ assetId: '42' }] })
    page.aiRecognize()
    calls[0].success({ statusCode: 429, data: { success: false, code, message: '请求暂时受限，请稍后再试' } })
    await settle()
    assert.equal(page.data.aiError, expected)
    assert.equal(calls.length, 1)
  }
})

test('AI confirmation cannot recognize a photo removed while the dialog is open', async () => {
  const { calls } = setup()
  let confirmation
  let toast = ''
  globalThis.wx.showModal = options => { confirmation = options }
  globalThis.wx.showToast = options => { toast = options.title }
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42', url: 'https://example.invalid/item.jpg' }] })
  page.aiRecognize()
  page.deleteImage({ currentTarget: { dataset: { index: 0 } } })
  confirmation.success({ confirm: true })
  assert.equal(calls.length, 0)
  assert.match(toast, /照片已变化/)
})

test('AI consent for the first photo does not transfer to a different photo', async () => {
  const { calls } = setup()
  let confirmation
  let toast = ''
  wx.showModal = options => { confirmation = options }
  wx.showToast = options => { toast = options.title }
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  page.setData({ imageAssets: [{ assetId: '43' }] })
  confirmation.success({ confirm: true })
  assert.equal(calls.length, 0)
  assert.match(toast, /重新确认/)
})

test('a late AI result cannot overwrite a newly opened edit form', async () => {
  const { calls } = setup()
  wx.showModal = options => options.success({ confirm: true })
  wx.showLoading = () => {}
  wx.hideLoading = () => {}
  wx.showToast = () => {}
  wx.setNavigationBarTitle = () => {}
  const page = await loadPage('publish')
  page.setData({ imageAssets: [{ assetId: '42' }] })
  page.aiRecognize()
  assert.match(calls[0].url, /\/ai\/recognize$/)
  page.activateEdit(17)
  calls[0].success({ statusCode: 200, data: {
    success: true, title: '旧图片识别结果', description: '旧描述', category: '生活用品'
  } })
  await settle()
  assert.equal(page.data.formData.title, '')
  calls[1].success({ statusCode: 200, data: {
    id: 17, title: '正在编辑的水杯', description: '新描述', locationName: '教学楼', images: '[]', tags: '[]'
  } })
  await settle()
  assert.equal(page.data.formData.title, '正在编辑的水杯')
})

test('chat with no conversation ID explains the broken link without polling', async () => {
  const { calls } = setup()
  let destination = ''
  wx.redirectTo = options => { destination = options.url }
  const page = await loadPage('chat')

  page.onLoad({})
  page.onShow()
  await page.retry()

  assert.equal(page.data.loading, false)
  assert.equal(page.data.missingConversation, true)
  assert.match(page.data.error, /从私信列表重新进入/)
  assert.equal(page._pollTimer, undefined)
  assert.equal(calls.length, 0)
  page.backToConversations()
  assert.equal(destination, '/pages/conversations/conversations')
})

test('chat loads older history, merges new messages and stops polling when hidden', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.onLoad({ id: 3 })
  page.onShow()
  try {
    assert.match(calls[0].url, /\/conversations\/3\/messages\?limit=50$/)
    calls[0].success({ statusCode: 200, data: {
      conversation: { id: 3, status: 'open' },
      messages: [{ id: 51, senderId: 7 }, { id: 52, senderId: 8 }], hasMore: true
    } })
    await settle()
    assert.equal(page.data.hasOlder, true)
    assert.equal(page.data.scrollTargetId, 'msg-52')
    assert.deepEqual(calls[1].data, { messageId: 52 })

    const older = page.loadOlder()
    assert.match(calls[2].url, /beforeId=51$/)
    calls[2].success({ statusCode: 200, data: {
      conversation: { id: 3, status: 'open' },
      messages: [{ id: 49, senderId: 8 }, { id: 50, senderId: 7 }], hasMore: false
    } })
    await older
    assert.deepEqual(page.data.messages.map(message => message.id), [49, 50, 51, 52])
    assert.equal(page.data.scrollTargetId, 'msg-51')

    const refresh = page.refresh()
    assert.match(calls[3].url, /\/conversations\/3\/messages\?limit=50$/)
    calls[3].success({ statusCode: 200, data: {
      conversation: { id: 3, status: 'closed' },
      messages: [{ id: 51, senderId: 7 }, { id: 52, senderId: 8 }, { id: 53, senderId: 8 }], hasMore: true
    } })
    await refresh
    assert.deepEqual(page.data.messages.map(message => message.id), [49, 50, 51, 52, 53])
    assert.equal(page.data.conversation.status, 'closed')
    assert.equal(page.data.scrollTargetId, 'msg-51')
    assert.equal(page.data.hasOlder, false)
    assert.equal(page.data.newCount, 1)

    page.jumpToLatest()
    assert.equal(page.data.scrollTargetId, 'msg-53')
    assert.equal(page.data.newCount, 0)
    assert.deepEqual(calls[4].data, { messageId: 53 })

    page.onHide()
    assert.equal(page._pollTimer, null)
    const count = calls.length
    await page.refresh()
    assert.equal(calls.length, count)
  } finally {
    page.onHide()
  }
})

test('chat read receipts use the last incoming message instead of the user own latest', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 5
  page._visible = true

  const loading = page.load()
  calls[0].success({ statusCode: 200, data: {
    conversation: { id: 5, status: 'open' },
    messages: [{ id: 51, senderId: 8 }, { id: 52, senderId: 7 }], hasMore: false
  } })
  await loading
  await settle()
  assert.equal(calls.length, 2)
  assert.deepEqual(calls[1].data, { messageId: 51 })
  calls[1].success({ statusCode: 200, data: { success: true } })
  await settle()

  const refresh = page.refresh()
  calls[2].success({ statusCode: 200, data: {
    conversation: { id: 5, status: 'open' },
    messages: [
      { id: 51, senderId: 8 }, { id: 52, senderId: 7 },
      { id: 53, senderId: 8 }, { id: 54, senderId: 7 }
    ],
    hasMore: false
  } })
  await refresh
  await settle()
  assert.equal(calls.length, 4)
  assert.deepEqual(calls[3].data, { messageId: 53 })
  calls[3].success({ statusCode: 200, data: { success: true } })
  await settle()

  page.setData({ messages: [
    ...page.data.messages,
    { id: 55, senderId: 8, mine: false },
    { id: 56, senderId: 7, mine: true }
  ] })
  page.jumpToLatest()
  assert.deepEqual(calls[4].data, { messageId: 55 })
})

test('chat refresh bridges multiple pages before displaying and marking the latest message read', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 4
  page._visible = true
  page.setData({ loading: false, conversation: { id: 4, status: 'open' }, messages: [{ id: 1, senderId: 8 }] })
  const response = (start, end, hasMore) => ({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' },
    messages: Array.from({ length: end - start + 1 }, (_, i) => ({ id: start + i, senderId: 8 })), hasMore
  } })
  const pending = page.refresh()
  calls[0].success(response(62, 111, true))
  await settle()
  assert.equal(calls.length, 2)
  assert.match(calls[1].url, /beforeId=62$/)
  assert.deepEqual(page.data.messages.map(m => m.id), [1])
  calls[1].success(response(12, 61, true))
  await settle()
  assert.match(calls[2].url, /beforeId=12$/)
  calls[2].success(response(1, 11, false))
  await pending
  assert.deepEqual(page.data.messages.map(m => m.id), Array.from({ length: 111 }, (_, i) => i + 1))
  assert.deepEqual(calls[3].data, { messageId: 111 })
  assert.equal(page.data.hasOlder, false)
})

test('failed chat gap catch-up keeps the displayed snapshot and read cursor for a safe retry', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 4
  page._visible = true
  page.setData({ loading: false, conversation: { id: 4, status: 'open' }, messages: [{ id: 1 }] })
  const latest = { statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: 52 }, { id: 53 }], hasMore: true
  } }
  const pending = page.refresh()
  calls[0].success(latest)
  await settle()
  assert.match(calls[1].url, /beforeId=52$/)
  calls[1].fail(new Error('offline'))
  await pending
  assert.deepEqual(page.data.messages.map(m => m.id), [1])
  assert.match(page.data.refreshError, /连接服务失败/)
  assert.equal(calls.length, 2)
  const retry = page.retryRefresh()
  calls[2].success(latest)
  await settle()
  calls[3].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'closed' }, messages: [{ id: 1 }, { id: 2 }], hasMore: false
  } })
  await retry
  assert.deepEqual(page.data.messages.map(m => m.id), [1, 2, 52, 53])
  assert.equal(page.data.conversation.status, 'closed')
  assert.equal(page.data.refreshError, '')
})

test('hiding chat during gap catch-up discards pending pages without marking unseen messages read', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 4
  page._visible = true
  page.setData({ loading: false, messages: [{ id: 1 }] })
  const pending = page.refresh()
  calls[0].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: 100 }], hasMore: true
  } })
  await settle()
  assert.equal(calls.length, 2)
  page.onHide()
  calls[1].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: 50 }], hasMore: true
  } })
  await pending
  assert.deepEqual(page.data.messages.map(m => m.id), [1])
  assert.equal(calls.length, 2)
})

test('chat rejects a non-advancing catch-up cursor instead of looping or marking a gap read', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 4
  page._visible = true
  page.setData({ loading: false, messages: [{ id: 1 }] })
  const response = { statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: 100 }], hasMore: true
  } }
  const pending = page.refresh()
  calls[0].success(response)
  await settle()
  calls[1].success(response)
  await pending
  assert.deepEqual(page.data.messages.map(m => m.id), [1])
  assert.match(page.data.refreshError, /消息分页异常/)
  assert.equal(calls.length, 2)
})

test('chat catch-up counts all new messages while history is being read and preserves older paging', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 4
  page._visible = true
  page._readingHistory = true
  page.setData({ loading: false, messages: [{ id: 10 }], hasOlder: true, scrollTargetId: 'msg-10' })
  const pending = page.refresh()
  calls[0].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: 13 }], hasMore: true
  } })
  await settle()
  calls[1].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: 9 }, { id: 10 }, { id: 11 }, { id: 12 }], hasMore: true
  } })
  await pending
  assert.deepEqual(page.data.messages.map(m => m.id), [10, 11, 12, 13])
  assert.equal(page.data.newCount, 3)
  assert.equal(page.data.hasOlder, true)
  assert.equal(page.data.scrollTargetId, 'msg-10')
  assert.equal(calls.length, 2)
  page.jumpToLatest()
  assert.deepEqual(calls[2].data, { messageId: 13 })
})

test('chat catch-up compares string cursors without rounding large message IDs', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.id = 4
  page._visible = true
  const first = '9007199254740992'
  const middle = '9007199254740993'
  const last = '9007199254740994'
  page.setData({ loading: false, messages: [{ id: first }] })
  const pending = page.refresh()
  calls[0].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: last }], hasMore: true
  } })
  await settle()
  calls[1].success({ statusCode: 200, data: {
    conversation: { id: 4, status: 'open' }, messages: [{ id: first }, { id: middle }], hasMore: false
  } })
  await pending
  assert.deepEqual(page.data.messages.map(m => m.id), [first, middle, last])
  assert.deepEqual(calls[2].data, { messageId: last })
})

test('chat refresh error preserves history and permits retry', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.onLoad({ id: 4 })
  page.onShow()
  try {
    calls[0].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'open' }, messages: [{ id: 1, senderId: 8 }], hasMore: false
    } })
    await settle()
    const refresh = page.refresh()
    calls[2].fail(new Error('offline'))
    await refresh
    assert.deepEqual(page.data.messages.map(message => message.id), [1])
    assert.match(page.data.refreshError, /连接服务失败/)
    const retry = page.retryRefresh()
    calls[3].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'open' }, messages: [{ id: 1, senderId: 8 }], hasMore: false
    } })
    await retry
    assert.equal(page.data.refreshError, '')
  } finally {
    page.onHide()
  }
})

test('chat recovers from an initial network error when polling succeeds', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.onLoad({ id: 4 })
  page.onShow()
  try {
    calls[0].fail(new Error('offline'))
    await settle()
    assert.match(page.data.error, /连接服务失败/)

    const refresh = page.refresh()
    calls[1].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'open' },
      messages: [{ id: 12, senderId: 8, content: '找到线索了' }], hasMore: false
    } })
    await refresh

    assert.equal(page.data.error, '')
    assert.equal(page.data.loading, false)
    assert.equal(page.data.conversation.status, 'open')
    assert.deepEqual(page.data.messages.map(message => message.id), [12])
    assert.deepEqual(calls[2].data, { messageId: 12 })
  } finally {
    page.onHide()
  }
})

test('reloading chat while a refresh is pending does not stop future polling', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.onLoad({ id: 4 })
  page.onShow()
  try {
    calls[0].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'open' }, messages: [], hasMore: false
    } })
    await settle()
    const staleRefresh = page.refresh()
    const reload = page.load()
    calls[2].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'closed' }, messages: [], hasMore: false
    } })
    await reload
    calls[1].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'open' }, messages: [], hasMore: false
    } })
    await staleRefresh
    assert.equal(page.data.conversation.status, 'closed')

    const nextRefresh = page.refresh()
    assert.equal(calls.length, 4)
    calls[3].success({ statusCode: 200, data: {
      conversation: { id: 4, status: 'closed' }, messages: [], hasMore: false
    } })
    await nextRefresh
  } finally {
    page.onHide()
  }
})

test('failed read receipt retries for the displayed message without marking unseen messages', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.onLoad({ id: 4 })
  page.onShow()
  try {
    const response = {
      conversation: { id: 4, status: 'open' },
      messages: [{ id: 11, senderId: 8 }], hasMore: false
    }
    calls[0].success({ statusCode: 200, data: response })
    await settle()
    assert.deepEqual(calls[1].data, { messageId: 11 })
    calls[1].fail(new Error('offline'))
    await settle()

    const retry = page.refresh()
    calls[2].success({ statusCode: 200, data: response })
    await retry
    assert.deepEqual(calls[3].data, { messageId: 11 })
    calls[3].success({ statusCode: 200, data: { success: true } })
    await settle()

    const refresh = page.refresh()
    calls[4].success({ statusCode: 200, data: response })
    await refresh
    assert.equal(calls.length, 5)
  } finally {
    page.onHide()
  }
})

test('sending a chat message does not erase text typed while it is in flight', async () => {
  const { calls } = setup()
  const page = await loadPage('chat')
  page.onLoad({ id: 3 })
  page._visible = true
  page.setData({ conversation: { id: 3, status: 'open' }, loading: false })
  page.input({ detail: { value: '第一条消息' } })
  page.send()
  assert.equal(calls.length, 1)
  assert.deepEqual(calls[0].data, { content: '第一条消息' })

  page.input({ detail: { value: '接着输入的草稿' } })
  calls[0].success({ statusCode: 200, data: { success: true } })
  await settle()
  assert.equal(page.data.draft, '接着输入的草稿')
  assert.equal(page.data.sending, false)
  assert.match(calls[1].url, /\/conversations\/3\/messages/)
  calls[1].success({ statusCode: 200, data: {
    conversation: { id: 3, status: 'open' }, messages: [], hasMore: false
  } })
  await settle()
  assert.equal(page.data.draft, '接着输入的草稿')
})

test('enabled pull-down refresh pages finish the gesture after loading', async () => {
  {
    const { calls } = setup()
    let stopped = 0
    wx.stopPullDownRefresh = () => { stopped++ }
    const page = await loadPage('my-claim')
    const refreshing = page.onPullDownRefresh()
    assert.match(calls[0].url, /\/applications\/my$/)
    calls[0].success({ statusCode: 200, data: [] })
    await refreshing
    assert.equal(calls.length, 1)
    assert.equal(stopped, 1)
  }

  {
    const { calls } = setup()
    let stopped = 0
    wx.stopPullDownRefresh = () => { stopped++ }
    const page = await loadPage('my-publish')
    const refreshing = page.onPullDownRefresh()
    assert.match(calls[0].url, /\/items\/my/)
    calls[0].success({ statusCode: 200, data: { items: [], total: 0 } })
    await refreshing
    assert.equal(stopped, 1)
  }

  {
    const { calls } = setup()
    let stopped = 0
    wx.stopPullDownRefresh = () => { stopped++ }
    const page = await loadPage('mine')
    const refreshing = page.onPullDownRefresh()
    assert.equal(calls.length, 3)
    calls[0].success({ statusCode: 200, data: { id: 7, status: 'authorized', role: 'user' } })
    calls[1].success({ statusCode: 200, data: { count: 0, notificationCount: 0, conversationCount: 0 } })
    calls[2].success({ statusCode: 200, data: { items: [], total: 0, resolvedCount: 0 } })
    await refreshing
    assert.equal(stopped, 1)
  }
})
