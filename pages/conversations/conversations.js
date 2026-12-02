import { conversationApi } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'

Page({
  data: { conversations: [], loading: true, error: '' },
  onShow() { this.load() },
  load() {
    const requestId = (this.loadRequestId || 0) + 1
    this.loadRequestId = requestId
    this.setData({ loading: true, error: '' })
    conversationApi.getConversations().then(res => {
      if (requestId !== this.loadRequestId) return
      const list = (res && res.conversations) || []
      this.setData({
        conversations: list.map(c => ({ ...c, timeAgo: formatTimeAgo(c.lastActivityAt || c.createdAt) })),
        loading: false
      })
    }).catch(err => {
      if (requestId !== this.loadRequestId) return
      this.setData({ conversations: [], loading: false, error: err.message || '加载失败' })
    })
  },
  retry() { this.load() },
  goDiscover() { wx.switchTab({ url: '/pages/index/index' }) },
  open(e) { wx.navigateTo({ url: '/pages/chat/chat?id=' + e.currentTarget.dataset.id }) }
})
