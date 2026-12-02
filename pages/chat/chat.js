import { conversationApi } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'

const PAGE_SIZE = 50

function compareMessageIds(left, right) {
  const a = String(left)
  const b = String(right)
  if (!/^[1-9][0-9]*$/.test(a) || !/^[1-9][0-9]*$/.test(b)) {
    throw new Error('消息分页异常，请重新连接')
  }
  return a.length === b.length ? (a === b ? 0 : a < b ? -1 : 1) : a.length - b.length
}

Page({
  data: {
    conversation: null, messages: [], scrollTargetId: '', draft: '',
    loading: true, error: '', missingConversation: false, refreshError: '', sending: false,
    hasOlder: false, loadingOlder: false, olderError: '', newCount: 0
  },
  onLoad(options) {
    this.id = options && options.id
    if (!this.id) this.setData({ loading: false, missingConversation: true, error: '缺少会话信息，请从私信列表重新进入' })
  },
  onShow() {
    if (!this.id) return
    this._visible = true
    this._readGeneration = (this._readGeneration || 0) + 1
    this._lastMarkedReadId = ''
    this._markingReadId = ''
    this.load()
    this.stopPolling()
    this._pollTimer = setInterval(() => this.refresh(), 10000)
  },
  onHide() {
    this._visible = false
    this._readGeneration = (this._readGeneration || 0) + 1
    this._markingReadId = ''
    this._requestId = (this._requestId || 0) + 1
    this._refreshing = false
    this._refreshPromise = null
    this.stopPolling()
  },
  onUnload() { this.onHide() },
  stopPolling() {
    if (this._pollTimer) clearInterval(this._pollTimer)
    this._pollTimer = null
  },
  mapMessages(messages) {
    const userId = getApp().globalData.userId
    return messages.map(message => ({
      ...message,
      mine: String(message.senderId) === String(userId),
      timeAgo: formatTimeAgo(message.createdAt)
    }))
  },
  lastIncomingMessageId(messages) {
    const userId = getApp().globalData.userId
    for (let index = messages.length - 1; index >= 0; index -= 1) {
      if (String(messages[index].senderId) !== String(userId)) return messages[index].id
    }
    return null
  },
  markVisibleRead(messageId) {
    if (!messageId) return
    const seenId = String(messageId)
    if (seenId === this._lastMarkedReadId || seenId === this._markingReadId) return
    const generation = this._readGeneration
    this._markingReadId = seenId
    conversationApi.markRead(this.id, messageId).then(() => {
      if (generation === this._readGeneration && this._markingReadId === seenId) this._lastMarkedReadId = seenId
    }).catch(() => {
      // Keep the read cursor pending so the next successful refresh can retry.
    }).finally(() => {
      if (generation === this._readGeneration && this._markingReadId === seenId) this._markingReadId = ''
    })
  },
  load() {
    const requestId = this._requestId = (this._requestId || 0) + 1
    this._readingHistory = false
    this._refreshing = false
    this._refreshPromise = null
    this.setData({ loading: true, loadingOlder: false, error: '', refreshError: '', olderError: '' })
    return conversationApi.getMessages(this.id, { limit: PAGE_SIZE }).then(res => {
      if (requestId !== this._requestId || !this._visible) return
      const messages = this.mapMessages(res.messages || [])
      this.setData({
        conversation: res.conversation, messages,
        hasOlder: !!res.hasMore, loadingOlder: false, newCount: 0,
        scrollTargetId: messages.length ? 'msg-' + messages[messages.length - 1].id : '',
        loading: false, error: ''
      })
      this.markVisibleRead(this.lastIncomingMessageId(messages))
    }).catch(err => {
      if (requestId !== this._requestId || !this._visible) return
      this.setData({ loading: false, error: err.message || '会话加载失败' })
    })
  },
  refresh(scrollToBottom = false) {
    if (!this._visible || this.data.loading) return Promise.resolve()
    if (this.data.loadingOlder) {
      return scrollToBottom && this._olderPromise
        ? this._olderPromise.then(() => this.refresh(true)) : Promise.resolve()
    }
    if (this._refreshing) {
      return scrollToBottom ? this._refreshPromise.then(() => this.refresh(true)) : this._refreshPromise
    }
    this._refreshing = true
    const requestId = this._requestId
    this._refreshPromise = conversationApi.getMessages(this.id, { limit: PAGE_SIZE }).then(async res => {
      if (requestId !== this._requestId || !this._visible) return
      const snapshot = this.data.messages || []
      const lastKnownId = snapshot.length ? snapshot[snapshot.length - 1].id : null
      // A recent page can move entirely beyond the displayed tail. Bridge the
      // gap before committing the snapshot or advancing its read cursor.
      let fetched = res.messages || []
      let batch = fetched
      while (lastKnownId && res.hasMore) {
        if (!batch.length) throw new Error('消息分页异常，请重新连接')
        const beforeId = batch[0].id
        if (compareMessageIds(beforeId, lastKnownId) <= 0) break
        res = await conversationApi.getMessages(this.id, { limit: PAGE_SIZE, beforeId })
        if (requestId !== this._requestId || !this._visible) return
        batch = res.messages || []
        if (batch.length && compareMessageIds(batch[0].id, beforeId) >= 0) {
          throw new Error('消息分页异常，请重新连接')
        }
        fetched = [...batch, ...fetched]
      }
      const recent = this.mapMessages(fetched)
      const existing = this.data.messages || []
      const ids = new Set(existing.map(message => String(message.id)))
      const added = recent.filter(message => !ids.has(String(message.id))
        && (!lastKnownId || compareMessageIds(message.id, lastKnownId) > 0))
      const messages = [...existing, ...added]
      const shouldScroll = scrollToBottom || !this._readingHistory
      if (scrollToBottom) this._readingHistory = false
      this.setData({
        conversation: res.conversation,
        messages,
        hasOlder: existing.length ? this.data.hasOlder : !!res.hasMore,
        loading: false,
        error: '',
        refreshError: '',
        newCount: shouldScroll ? 0 : this.data.newCount + added.length,
        scrollTargetId: shouldScroll && messages.length
          ? 'msg-' + messages[messages.length - 1].id : this.data.scrollTargetId
      })
      if (shouldScroll) this.markVisibleRead(this.lastIncomingMessageId(messages))
    }).catch(err => {
      if (requestId === this._requestId && this._visible) {
        this.setData({ refreshError: err.message || '新消息刷新失败，请重试' })
      }
    }).finally(() => {
      if (requestId === this._requestId) this._refreshing = false
    })
    return this._refreshPromise
  },
  loadOlder() {
    if (!this._visible || !this.data.hasOlder || this.data.loadingOlder || !this.data.messages.length) return Promise.resolve()
    const firstId = this.data.messages[0].id
    const requestId = this._requestId
    this.setData({ loadingOlder: true, olderError: '' })
    this._olderPromise = conversationApi.getMessages(this.id, { limit: PAGE_SIZE, beforeId: firstId }).then(res => {
      if (requestId !== this._requestId || !this._visible) return
      const ids = new Set(this.data.messages.map(message => String(message.id)))
      const older = this.mapMessages(res.messages || []).filter(message => !ids.has(String(message.id)))
      this.setData({
        messages: [...older, ...this.data.messages],
        hasOlder: !!res.hasMore,
        loadingOlder: false,
        scrollTargetId: 'msg-' + firstId
      })
      this._readingHistory = true
    }).catch(err => {
      if (requestId !== this._requestId || !this._visible) return
      this.setData({ loadingOlder: false, olderError: err.message || '加载旧消息失败，请重试' })
    })
    return this._olderPromise
  },
  retry() { return this.id ? this.load() : Promise.resolve() },
  backToConversations() { wx.redirectTo({ url: '/pages/conversations/conversations' }) },
  retryRefresh() { return this.refresh() },
  jumpToLatest() {
    const messages = this.data.messages
    if (!messages.length) return
    this._readingHistory = false
    this.setData({ scrollTargetId: 'msg-' + messages[messages.length - 1].id, newCount: 0 })
    this.markVisibleRead(this.lastIncomingMessageId(messages))
  },
  input(e) {
    this._draftRevision = (this._draftRevision || 0) + 1
    this.setData({ draft: e.detail.value })
  },
  send() {
    const content = this.data.draft.trim()
    if (!content || this.data.sending || !this.data.conversation || this.data.conversation.status !== 'open') return
    const draftRevision = this._draftRevision || 0
    this.setData({ sending: true })
    conversationApi.sendMessage(this.id, content).then(() => {
      this.setData({ draft: draftRevision === (this._draftRevision || 0) ? '' : this.data.draft, sending: false })
      return this.refresh(true)
    }).catch(err => {
      this.setData({ sending: false })
      wx.showToast({ title: err.message || '发送失败', icon: 'none' })
    })
  }
})
