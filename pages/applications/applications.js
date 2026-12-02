import { applicationApi, itemApi } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'

Page({
  data: { applications: [], loading: true, error: '', missingItem: false, handlingId: null,
    handlingAction: '', itemCanHandle: false, itemExpired: false, itemStatus: '',
    itemStateError: '', itemStateRetryable: false },
  onLoad(options) {
    this.itemId = options && options.itemId
    if (!this.itemId) this.setData({ loading: false, missingItem: true, error: '缺少物品信息，请从物品详情重新进入' })
  },
  onShow() { if (this.itemId) this.load() },
  load() {
    const requestId = (this.loadRequestId || 0) + 1
    this.loadRequestId = requestId
    this.setData({ loading: true, error: '' })
    return Promise.allSettled([applicationApi.getByItem(this.itemId), itemApi.getItem(this.itemId)]).then(([applicationsResult, itemResult]) => {
      if (requestId !== this.loadRequestId) return
      if (applicationsResult.status === 'rejected') throw applicationsResult.reason
      const list = applicationsResult.value
      const item = itemResult.status === 'fulfilled' ? itemResult.value : null
      const expires = item && item.expireAt ? new Date(item.expireAt).getTime() : NaN
      const itemExpired = !!item && (item.status === 'expired' || (item.status === 'active' &&
        (!Number.isFinite(expires) || expires <= Date.now())))
      const missing = itemResult.status === 'rejected' && itemResult.reason && itemResult.reason.code === 404
      const itemStateError = item ? '' : missing
        ? '物品已移除，申请记录仅供查看' : '物品状态暂不可确认，请重试'
      this.setData({
        applications: (Array.isArray(list) ? list : []).map(a => ({ ...a, timeAgo: formatTimeAgo(a.createdAt) })),
        loading: false, itemStatus: item ? item.status : '', itemExpired,
        itemCanHandle: !!item && item.status === 'active' && !itemExpired,
        itemStateError, itemStateRetryable: !!itemStateError && !missing
      })
    }).catch(err => {
      if (requestId !== this.loadRequestId) return
      this.setData({ loading: false, applications: [], itemCanHandle: false,
        itemExpired: false, itemStatus: '', itemStateError: '', itemStateRetryable: false,
        error: err.message || '加载失败' })
    })
  },
  retry() { if (this.itemId) this.load() },
  handle(e) {
    if (this.data.handlingId !== null) return
    if (!this.data.itemCanHandle) {
      wx.showToast({ title: this.data.itemExpired ? '物品已过期，请先延期' : '物品状态已变化，请刷新', icon: 'none' })
      return
    }
    const { id, action } = e.currentTarget.dataset
    this.setData({ handlingId: Number(id), handlingAction: action })
    wx.showModal({
      title: action === 'accept' ? '批准申请' : '拒绝申请',
      content: action === 'accept' ? '批准后物品进入处理中，并开启私信。其他待处理申请将关闭。' : '确定拒绝此申请吗？',
      success: result => {
        if (!result.confirm) {
          this.setData({ handlingId: null, handlingAction: '' })
          return
        }
        applicationApi.handle(id, action).then(res => {
          this.load()
          if (res.conversationId) wx.navigateTo({ url: '/pages/chat/chat?id=' + res.conversationId })
          else wx.showToast({ title: '已处理', icon: 'success' })
        }).catch(err => wx.showToast({ title: err.message || '处理失败', icon: 'none' }))
          .finally(() => this.setData({ handlingId: null, handlingAction: '' }))
      },
      fail: () => this.setData({ handlingId: null, handlingAction: '' })
    })
  },
  goToItem() { if (this.itemId) wx.navigateTo({ url: '/pages/detail/detail?id=' + this.itemId }) },
  goChats() { wx.navigateTo({ url: '/pages/conversations/conversations' }) }
})
