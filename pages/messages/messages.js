import { messageApi } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'

function maxLoadedMessageId(messages) {
  let maxId = null
  for (const message of messages) {
    const id = Number(message && message.id)
    if (!Number.isInteger(id) || id <= 0) continue
    if (maxId === null || id > maxId) maxId = id
  }
  return maxId
}

Page({
  data: {
    messages: [],
    isLoading: true,
    error: '',
    page: 1,
    total: null,
    hasMore: false,
    loadingMore: false,
    loadMoreError: '',
    markingAll: false,
    conversationUnreadCount: null,
    notificationUnreadCount: null
  },

  onShow() {
    this.loadMessages()
    this.loadUnreadSummary()
  },

  loadUnreadSummary() {
    const requestId = (this.countRequestId || 0) + 1
    this.countRequestId = requestId
    this.setData({ conversationUnreadCount: null, notificationUnreadCount: null })
    return messageApi.getUnreadCount()
      .then(res => {
        if (requestId !== this.countRequestId) return
        this.setData({
          conversationUnreadCount: res && typeof res.conversationCount === 'number' ? res.conversationCount : null,
          notificationUnreadCount: res && typeof res.notificationCount === 'number' ? res.notificationCount : null
        })
      })
      .catch(() => {
        if (requestId === this.countRequestId) {
          this.setData({ conversationUnreadCount: null, notificationUnreadCount: null })
        }
      })
  },

  loadMessages() {
    const requestId = (this.messagesRequestId || 0) + 1
    this.messagesRequestId = requestId
    this.setData({ isLoading: true, loadingMore: false, error: '', loadMoreError: '', hasMore: false, markingAll: false })
    return this.fetchMessages(1, requestId)
  },

  loadMore() {
    if (this.data.isLoading || this.data.loadingMore || !this.data.hasMore) return
    this.setData({ loadingMore: true, loadMoreError: '' })
    return this.fetchMessages(this.data.page + 1, this.messagesRequestId)
  },

  fetchMessages(page, requestId) {
    return messageApi.getMessages({ page, pageSize: 20 })
      .then(res => {
        if (requestId !== this.messagesRequestId) return
        const list = Array.isArray(res) ? res : ((res && res.messages) || [])
        const incoming = list.map(msg => {
          msg.timeAgo = formatTimeAgo(msg.createdAt)
          return msg
        })
        const messages = page === 1 ? incoming : this.data.messages.concat(incoming)
        const total = res && !Array.isArray(res) && typeof res.total === 'number' ? res.total : null
        this.setData({
          messages, page, total,
          hasMore: total === null ? list.length === 20 : list.length > 0 && messages.length < total,
          isLoading: false,
          loadingMore: false,
          error: '', loadMoreError: ''
        })
      })
      .catch(err => {
        if (requestId !== this.messagesRequestId) return
        console.error('加载消息失败:', err)
        if (page === 1) this.setData({ messages: [], page: 1, total: null, hasMore: false,
          isLoading: false, loadingMore: false, error: err.message || '消息加载失败，请重试' })
        else this.setData({ loadingMore: false, loadMoreError: err.message || '加载更多失败，请重试' })
      })
      .finally(() => {
        if (page === 1 && requestId === this.messagesRequestId) wx.stopPullDownRefresh()
      })
  },

  retry() { this.loadMessages() },
  goChats() { wx.navigateTo({ url: '/pages/conversations/conversations' }) },
  markAsRead(messageId) {
    const original = this.data.messages.find(msg => String(msg.id) === String(messageId))
    if (!original || original.isRead) return
    const requestId = this.messagesRequestId
    const token = wx.getStorageSync('token')
    const allReadGeneration = this._allReadGeneration || 0
    // 立即更新本地状态（乐观更新）
    this.setData({
      messages: this.data.messages.map(msg =>
        String(msg.id) === String(messageId) ? { ...msg, isRead: true } : msg
      )
    })
    messageApi.markRead(messageId)
      .then(() => {
        if (requestId !== this.messagesRequestId || token !== wx.getStorageSync('token')
          || allReadGeneration !== (this._allReadGeneration || 0)) return
        this.loadUnreadSummary()
      })
      .catch(err => {
        if (requestId !== this.messagesRequestId || token !== wx.getStorageSync('token')
          || allReadGeneration !== (this._allReadGeneration || 0)) return
        console.error('标记已读失败:', err)
        // 只回滚这条通知，避免覆盖期间加载的下一页或其他已读操作。
        this.setData({ messages: this.data.messages.map(msg =>
          String(msg.id) === String(messageId) ? { ...msg, isRead: original.isRead } : msg
        ) })
      })
  },

  goToDetail(e) {
    const itemId = e.currentTarget.dataset.itemId
    const messageId = e.currentTarget.dataset.id
    if (itemId) {
      // 有关联物品，跳转详情页
      this.markAsRead(messageId)
      wx.navigateTo({
        url: `/pages/detail/detail?id=${itemId}`
      })
    } else {
      // 系统通知，只标记已读
      this.markAsRead(messageId)
    }
  },

  markAllRead() {
    if (this.data.markingAll || this.data.isLoading) return Promise.resolve()
    const maxId = maxLoadedMessageId(this.data.messages)
    if (!maxId) return Promise.resolve()
    const requestId = this.messagesRequestId
    const token = wx.getStorageSync('token')
    const unreadIds = new Set(this.data.messages.filter(msg => !msg.isRead).map(msg => String(msg.id)))
    this.setData({ markingAll: true })
    return messageApi.markAllRead(maxId)
      .then(res => {
        if (!res || res.success !== true) throw new Error('操作未完成，请重试')
        if (requestId !== this.messagesRequestId || token !== wx.getStorageSync('token')) return
        this._allReadGeneration = (this._allReadGeneration || 0) + 1
        const messages = this.data.messages.map(msg =>
          unreadIds.has(String(msg.id)) ? { ...msg, isRead: true } : msg
        )
        this.setData({ messages,
          notificationUnreadCount: messages.filter(msg => !msg.isRead).length })
        this.loadUnreadSummary()
        wx.showToast({ title: '已全部标为已读', icon: 'success' })
      })
      .catch(err => {
        if (requestId === this.messagesRequestId && token === wx.getStorageSync('token')) {
          wx.showToast({ title: err.message || '操作失败，请重试', icon: 'none' })
        }
      })
      .finally(() => {
        if (requestId === this.messagesRequestId) {
          this.setData({ markingAll: false })
        }
      })
  },

  goBack() {
    wx.navigateBack()
  },

  onPullDownRefresh() {
    this.loadMessages()  // loadMessages 内部会在完成时调用 stopPullDownRefresh
  }
})
