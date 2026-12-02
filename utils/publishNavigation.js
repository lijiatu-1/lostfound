// Keep new-post and edit intents mutually exclusive across the persistent tab.
function openPublish(intent) {
  const app = getApp()
  const request = {}
  app.globalData.publishNavigation = request
  app.globalData.publishType = intent.type || null
  app.globalData.editItemId = intent.editItemId || null
  const fail = () => {
    // Do not clear a newer request or an intent already consumed by onShow.
    if (app.globalData.publishNavigation !== request) return
    app.globalData.publishNavigation = null
    app.globalData.publishType = null
    app.globalData.editItemId = null
    wx.showToast({ title: '发布页打开失败，请重试', icon: 'none' })
  }
  try {
    wx.switchTab({ url: '/pages/publish/publish', fail })
  } catch {
    fail()
  }
}

export function openNewPublish(type = 'lost') {
  openPublish({ type: type === 'found' ? 'found' : 'lost' })
}

export function openItemEditor(itemId) {
  if (!itemId) {
    wx.showToast({ title: '物品链接无效，请重新打开', icon: 'none' })
    return
  }
  openPublish({ editItemId: itemId })
}
