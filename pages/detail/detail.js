import { authApi, itemApi, applicationApi, commentApi, resolveAssetUrl, cacheLocalItemPreview } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'
import { openItemEditor } from '../../utils/publishNavigation.js'

Page({
  data: {
    item: null,
    failedImageIndexes: {},
    comments: [],
    commentError: '',
    isLoading: true,
    error: '',
    missingItem: false,
    isOwner: false,
    isAuthenticated: false,
    authLoading: false,
    authError: '',
    canInteract: false,
    isTimeExpired: false,
    canRenew: false,
    commentContent: '',
    applicationSheetOpen: false,
    applicationDraft: '',
    applicationStatus: '',
    applicationLoading: false,
    applicationLookupError: '',
    applying: false,
    commentSubmitting: false,
    ownerAction: ''
  },

  onLoad(options) {
    this.itemId = options && options.id
    if (!this.itemId) this.setData({ isLoading: false, missingItem: true, error: '缺少物品信息，请从发现列表重新打开' })
  },

  onShow() {
    if (this.itemId) {
      this.applicationRequestId = (this.applicationRequestId || 0) + 1
      this.setData({ applicationStatus: '', applicationLoading: false, applicationLookupError: '' })
      Promise.all([this.refreshAuthStatus(), this.loadItem()]).then(() => this.loadApplicationStatus())
    }
  },

  refreshAuthStatus() {
    const requestId = (this.authRequestId || 0) + 1
    this.authRequestId = requestId
    this.setData({ authLoading: true, authError: '', isOwner: false, isAuthenticated: false })
    return authApi.getUser().then(user => {
      if (requestId !== this.authRequestId) return
      if (!user || !user.status) throw new Error('用户状态返回异常')
      const app = getApp()
      app.globalData.userId = user.id || ''
      app.globalData.isAuthenticated = user.status === 'authorized'
      app.globalData.isAdmin = user.role === 'admin'
      this.setData({
        isOwner: !!this.data.item && !!user.id && String(user.id) === String(this.data.item.publisherId),
        isAuthenticated: app.globalData.isAuthenticated,
        authLoading: false
      })
    }).catch(err => {
      if (requestId !== this.authRequestId) return
      this.setData({ isOwner: false, isAuthenticated: false, authLoading: false, authError: err.message || '认证状态加载失败' })
    })
  },

  loadItem() {
    const requestId = (this.itemRequestId || 0) + 1
    this.itemRequestId = requestId
    this.setData({ isLoading: true, error: '' })
    return itemApi.getItem(this.itemId).then(item => {
      if (requestId !== this.itemRequestId) return
      if (!item) throw new Error('未找到该物品')
      let images = []
      let tags = []
      try { images = JSON.parse(item.images || '[]') } catch (e) {}
      try { tags = JSON.parse(item.tags || '[]') } catch (e) {}
      item.imageList = Array.isArray(images) ? images.map(resolveAssetUrl).filter(Boolean) : []
      item.tagList = Array.isArray(tags) ? tags : []
      item.timeAgo = formatTimeAgo(item.createdAt)
      const app = getApp()
      const expires = item.expireAt ? new Date(item.expireAt).getTime() : NaN
      const isTimeExpired = !Number.isFinite(expires) || expires <= Date.now()
      const canInteract = item.status === 'active' && !isTimeExpired
      this.setData({
        item,
        failedImageIndexes: {},
        isOwner: !this.data.authLoading && !this.data.authError && !!app.globalData.userId && String(app.globalData.userId) === String(item.publisherId),
        isAuthenticated: !this.data.authLoading && !this.data.authError && !!app.globalData.isAuthenticated,
        canInteract,
        applicationSheetOpen: this.data.applicationSheetOpen && canInteract,
        isTimeExpired: item.status === 'active' && isTimeExpired,
        canRenew: item.status === 'expired' || (item.status === 'active' &&
          (!Number.isFinite(expires) || expires <= Date.now() + 3 * 86400000)),
        isLoading: false
      })
      if (item.type === 'lost') this.loadComments(item.id)
      else {
        this.commentRequestId = (this.commentRequestId || 0) + 1
        this.setData({ comments: [], commentError: '' })
      }
    }).catch(err => {
      if (requestId !== this.itemRequestId) return
      this.commentRequestId = (this.commentRequestId || 0) + 1
      this.setData({ isLoading: false, item: null, comments: [], commentError: '',
        applicationSheetOpen: false, error: err.message || '加载失败，请重试' })
    })
  },

  onDetailImageError(e) {
    const index = Number(e.currentTarget.dataset.index)
    const src = e.currentTarget.dataset.src
    if (!Number.isInteger(index) || index < 0 || !this.data.item || this.data.item.imageList[index] !== src) return
    this.setData({ failedImageIndexes: { ...this.data.failedImageIndexes, [index]: true } })
    cacheLocalItemPreview(src).then(localPath => {
      if (!this.data.item || this.data.item.imageList[index] !== src) return
      const imageList = [...this.data.item.imageList]
      imageList[index] = localPath
      this.setData({ item: { ...this.data.item, imageList },
        failedImageIndexes: { ...this.data.failedImageIndexes, [index]: false } })
    }).catch(() => {})
  },

  retry() {
    if (!this.itemId) return Promise.resolve()
    return Promise.all([this.refreshAuthStatus(), this.loadItem()])
      .then(() => this.loadApplicationStatus())
  },

  backToDiscovery() { wx.switchTab({ url: '/pages/index/index' }) },

  loadApplicationStatus() {
    const item = this.data.item
    if (!item || !this.data.isAuthenticated || this.data.isOwner) return
    const requestId = (this.applicationRequestId || 0) + 1
    this.applicationRequestId = requestId
    this.setData({ applicationLoading: true, applicationLookupError: '' })
    return applicationApi.getMineForItem(item.id).then(result => {
      if (requestId !== this.applicationRequestId || !this.data.item
        || String(this.data.item.id) !== String(item.id)) return
      this.setData({ applicationStatus: result && result.application ? result.application.status : '' })
    }).catch(err => {
      if (requestId !== this.applicationRequestId) return
      this.setData({ applicationLookupError: err.message || '申请状态获取失败' })
    }).finally(() => {
      if (requestId === this.applicationRequestId) this.setData({ applicationLoading: false })
    })
  },

  loadComments(itemId) {
    const requestId = (this.commentRequestId || 0) + 1
    this.commentRequestId = requestId
    this.setData({ commentError: '' })
    commentApi.getByItem(itemId).then(res => {
      if (requestId !== this.commentRequestId || !this.data.item
        || String(this.data.item.id) !== String(itemId)) return
      this.setData({ comments: (Array.isArray(res) ? res : []).map(c => ({
        ...c, timeAgo: formatTimeAgo(c.createdAt)
      })) })
    }).catch(err => {
      if (requestId !== this.commentRequestId || !this.data.item
        || String(this.data.item.id) !== String(itemId)) return
      this.setData({ comments: [], commentError: err.message || '评论加载失败' })
    })
  },
  retryComments() { if (this.data.item) this.loadComments(this.data.item.id) },

  goEdit() {
    openItemEditor(this.data.item && this.data.item.id)
  },
  goToAuth() { wx.navigateTo({ url: '/pages/auth/auth' }) },
  goToMyApplications() { wx.navigateTo({ url: '/pages/my-claim/my-claim' }) },
  goConversations() { wx.navigateTo({ url: '/pages/conversations/conversations' }) },
  goApplications() {
    wx.navigateTo({ url: '/pages/applications/applications?itemId=' + this.data.item.id })
  },

  apply() {
    const item = this.data.item
    if (!item || !this.data.canInteract || this.data.applying || this.data.applicationSheetOpen || this.data.isOwner) return
    if (this.data.authLoading) { wx.showToast({ title: '正在核验身份，请稍后', icon: 'none' }); return }
    if (this.data.authError) { this.refreshAuthStatus(); wx.showToast({ title: '正在重新核验身份', icon: 'none' }); return }
    if (!this.data.isAuthenticated) { this.goToAuth(); return }
    if (this.data.applicationStatus) { this.goToMyApplications(); return }
    if (this.data.applicationLoading || this.data.applicationLookupError) {
      if (this.data.applicationLookupError) this.loadApplicationStatus()
      return
    }
    this.setData({ applicationSheetOpen: true })
  },

  onApplicationInput(e) {
    if (this.data.applying) return
    this.setData({ applicationDraft: e.detail.value })
  },

  closeApplicationSheet() {
    if (this.data.applying) return
    this.setData({ applicationSheetOpen: false })
  },

  submitApplication() {
    const item = this.data.item
    if (!this.data.applicationSheetOpen || !item || !this.data.canInteract
      || !this.data.isAuthenticated || this.data.isOwner || this.data.applying) return
    const content = this.data.applicationDraft.trim()
    if (!content || content.length > 500) {
      wx.showToast({ title: content ? '申请内容不能超过500字' : '请填写申请内容', icon: 'none' })
      return
    }
    this.setData({ applying: true })
    applicationApi.apply({ itemId: item.id, content })
      .then(() => {
        this.setData({ applicationSheetOpen: false, applicationDraft: '', applicationStatus: 'pending' })
        wx.showToast({ title: '申请已提交', icon: 'success' })
      })
      .catch(err => wx.showToast({ title: err.message || '提交失败，请重试', icon: 'none' }))
      .finally(() => this.setData({ applying: false }))
  },

  onCommentInput(e) { this.setData({ commentContent: e.detail.value }) },
  submitComment() {
    if (!this.data.canInteract || !this.data.item || !this.data.isAuthenticated
      || this.data.isOwner || this.data.commentSubmitting) return
    const draft = this.data.commentContent
    const content = draft.trim()
    if (!content) return
    this.setData({ commentSubmitting: true })
    commentApi.add({ itemId: this.data.item.id, content }).then(() => {
      if (this.data.commentContent === draft) this.setData({ commentContent: '' })
      this.loadComments(this.data.item.id)
    }).catch(err => wx.showToast({ title: err.message || '发表失败', icon: 'none' }))
      .finally(() => this.setData({ commentSubmitting: false }))
  },

  runOwnerAction(action, allowedStatuses, apiCall, options = {}) {
    const item = this.data.item
    if (!item || !this.data.isOwner || this.data.ownerAction || this.data.authLoading
      || this.data.authError || !allowedStatuses.includes(item.status)
      || (action === 'renew' && !this.data.canRenew)) return
    this.setData({ ownerAction: action })
    const unlock = () => this.setData({ ownerAction: '' })
    const execute = () => apiCall(item.id)
      .then(res => {
        if (res && res.success === false) throw new Error(res.message || '操作失败')
        if (action === 'delete') wx.navigateBack()
        else return this.loadItem()
      })
      .catch(err => wx.showToast({ title: err.message || options.error || '操作失败', icon: 'none' }))
      .finally(unlock)
    if (!options.title) return execute()
    wx.showModal({
      title: options.title,
      content: options.content,
      success: res => { if (res.confirm) execute(); else unlock() },
      fail: unlock
    })
  },

  markResolved() {
    this.runOwnerAction('resolve', ['active', 'processing', 'expired'], id => itemApi.resolve(id), {
      title: '确认结案', content: '结案后私信历史仍可查看，但不能再发送。', error: '结案失败'
    })
  },
  reopenItem() {
    this.runOwnerAction('reopen', ['processing'], id => itemApi.reopen(id), {
      title: '重新开放', content: '当前私信将关闭，物品重新出现在发现列表。', error: '重新开放失败'
    })
  },
  renewItem() {
    this.runOwnerAction('renew', ['active', 'expired'], id => itemApi.renew(id), { error: '延期失败' })
  },
  deleteItem() {
    this.runOwnerAction('delete', ['active', 'processing', 'resolved', 'expired'], id => itemApi.delete(id), {
      title: '确认删除', content: '此物品将不再公开展示。', error: '删除失败'
    })
  },
  previewImage(e) {
    wx.previewImage({ current: e.currentTarget.dataset.src, urls: this.data.item.imageList })
  }
})
