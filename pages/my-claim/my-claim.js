import { applicationApi, conversationApi } from '../../utils/api.js'
import { formatTimeAgo, getStatusText } from '../../utils/formatTime.js'

Page({
  data: {
    claimList: [],
    error: '',
    conversationError: '',
    loading: true
  },

  onShow() {
    this.loadClaimList()
  },

  onPullDownRefresh() {
    return this.loadClaimList().finally(() => wx.stopPullDownRefresh())
  },

  loadClaimList() {
    const requestId = (this.claimRequestId || 0) + 1
    this.claimRequestId = requestId
    this.setData({ loading: true, error: '', conversationError: '' })
    return applicationApi.getMyApplications().then(res => {
      if (requestId !== this.claimRequestId) return
      const list = (Array.isArray(res) ? res : []).map(app => ({
        ...app,
        timeAgo: formatTimeAgo(app.createdAt),
        statusText: getStatusText(app.status)
      }))
      this.setData({ claimList: list, error: '', loading: false })
      if (!list.some(app => app.status === 'accepted')) return
      return conversationApi.getConversations().then(result => {
        if (requestId !== this.claimRequestId) return
        const byApplication = {}
        ;((result && result.conversations) || []).forEach(c => { byApplication[c.applicationId] = c.id })
        this.setData({ claimList: list.map(a => ({ ...a, conversationId: byApplication[a.id] || null })) })
      }).catch(err => {
        if (requestId === this.claimRequestId) {
          this.setData({ conversationError: err.message || '私信入口加载失败' })
        }
      })
    }).catch(err => {
        if (requestId !== this.claimRequestId) return
        console.error('加载我的申请失败:', err)
        this.setData({ claimList: [], error: err.message || '加载失败，请重试', loading: false })
      })
  },

  retry() { this.loadClaimList() },
  goExplore() { wx.switchTab({ url: '/pages/index/index' }) },
  goToChat(e) {
    wx.navigateTo({ url: '/pages/chat/chat?id=' + e.currentTarget.dataset.id })
  },
  goToDetail(e) {
    const applicationId = e.currentTarget.dataset.applicationId
    const application = this.data.claimList.find(app => String(app.id) === String(applicationId))
    if (!application || application.itemRemoved) {
      wx.showToast({ title: '物品已移除，申请记录仍可查看', icon: 'none' })
      return
    }
    const itemId = application.itemId
    if (itemId) {
      wx.navigateTo({
        url: '/pages/detail/detail?id=' + itemId
      })
    }
  }
})
