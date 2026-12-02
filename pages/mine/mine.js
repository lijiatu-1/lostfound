import { authApi, itemApi, messageApi, resolveAssetUrl } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'
import { openNewPublish } from '../../utils/publishNavigation.js'

Page({
  data: {
    user: {},
    isAuthenticated: false,
    isAdmin: false,
    certificationStatus: 'none',
    certificationLabel: '尚未完成校园认证',
    certificationActionLabel: '去认证',
    certificationStateClass: 'unauthenticated',
    unreadCount: null,
    notificationUnreadCount: null,
    conversationUnreadCount: null,
    myItems: [],
    publishCount: null,
    resolvedCount: null,
    isLoading: true,
    error: '',
    unreadError: '',
    itemsError: '',
    profileEditorOpen: false,
    profileDraft: '',
    profileSaving: false,
    profileError: ''
  },

  onShow() {
    this.loadUserInfo()  // 从认证页返回后需要刷新认证状态
    this.loadUnreadCount()
    this.loadMyItems()
  },

  onPullDownRefresh() {
    return Promise.all([this.loadUserInfo(), this.loadUnreadCount(), this.loadMyItems()])
      .finally(() => wx.stopPullDownRefresh())
  },

  loadUserInfo() {
    const requestId = (this.userRequestId || 0) + 1
    this.userRequestId = requestId
    this.setData({ isLoading: true, error: '' })
    return authApi.getUser()
      .then(res => {
        if (requestId !== this.userRequestId) return
        if (!res || !res.id || !res.status) throw new Error('用户信息返回异常')
        const user = res
        const isAuthenticated = user.status === 'authorized'
        const certificationStatus = user.certificationStatus || 'none'
        const pending = !isAuthenticated && certificationStatus === 'pending'
        const rejected = !isAuthenticated && certificationStatus === 'rejected'
        this.setData({
          user: user,
          isAuthenticated,
          isAdmin: user.role === 'admin',
          certificationStatus,
          certificationLabel: isAuthenticated ? '✓ 已完成校园认证'
            : pending ? '资料正在审核' : rejected ? '认证未通过' : '尚未完成校园认证',
          certificationActionLabel: pending ? '审核中' : rejected ? '重新提交' : '去认证',
          certificationStateClass: isAuthenticated ? 'authenticated' : pending ? 'pending' : 'unauthenticated',
          error: ''
        })

        const app = getApp()
        app.globalData.userId = user.id || ''
        app.globalData.isAuthenticated = isAuthenticated
        app.globalData.isAdmin = user.role === 'admin'
      })
      .catch(err => {
        if (requestId !== this.userRequestId) return
        console.error('加载用户信息失败:', err)
        this.setData({ user: {}, isAuthenticated: false, isAdmin: false,
          certificationStatus: 'none', certificationLabel: '尚未完成校园认证',
          certificationActionLabel: '去认证', certificationStateClass: 'unauthenticated',
          error: err.message || '用户信息加载失败' })
        // A temporary network failure is not proof that the account lost approval.
        // The API layer separately clears global identity on a real HTTP 401.
      })
      .finally(() => {
        if (requestId === this.userRequestId) this.setData({ isLoading: false })
      })
  },

  retry() { this.loadUserInfo(); this.loadUnreadCount(); this.loadMyItems() },
  loadUnreadCount() {
    const requestId = (this.unreadRequestId || 0) + 1
    this.unreadRequestId = requestId
    return messageApi.getUnreadCount()
      .then(res => {
        if (requestId !== this.unreadRequestId) return
        this.setData({
          unreadCount: res && typeof res.count === 'number' ? res.count : null,
          notificationUnreadCount: res && typeof res.notificationCount === 'number' ? res.notificationCount : null,
          conversationUnreadCount: res && typeof res.conversationCount === 'number' ? res.conversationCount : null,
          unreadError: res && typeof res.count === 'number' ? '' : '未读数暂时无法获取'
        })
      })
      .catch(err => {
        if (requestId !== this.unreadRequestId) return
        console.error('获取未读消息数失败:', err)
        this.setData({ unreadCount: null, notificationUnreadCount: null, conversationUnreadCount: null,
          unreadError: err.message || '未读数暂时无法获取' })
      })
  },

  loadMyItems() {
    const requestId = (this.itemsRequestId || 0) + 1
    this.itemsRequestId = requestId
    return itemApi.getMyItems()
      .then(res => {
        if (requestId !== this.itemsRequestId) return
        const list = (res && res.items) || res || []
        const items = list.map(item => {
          if (item.images) {
            try {
              const imgList = JSON.parse(item.images)
              item.image = resolveAssetUrl(imgList[0]) || ''
            } catch (e) {
              item.image = ''
            }
          }
          item.timeAgo = formatTimeAgo(item.createdAt)
          return item
        })
        this.setData({
          myItems: items,
          publishCount: res && !Array.isArray(res) && typeof res.total === 'number' ? res.total : null,
          resolvedCount: res && !Array.isArray(res) && typeof res.resolvedCount === 'number' ? res.resolvedCount : null,
          itemsError: ''
        })
      })
      .catch(err => {
        if (requestId !== this.itemsRequestId) return
        console.error('加载我的发布失败:', err)
        this.setData({ myItems: [], publishCount: null, resolvedCount: null, itemsError: err.message || '我的发布统计加载失败' })
      })
  },

  goToMyApplications() { wx.navigateTo({ url: '/pages/my-claim/my-claim' }) },
  goToConversations() { wx.navigateTo({ url: '/pages/conversations/conversations' }) },
  goToMyPublish() {
    wx.navigateTo({
      url: '/pages/my-publish/my-publish'
    })
  },

  goToResolved() {
    wx.navigateTo({ url: '/pages/my-publish/my-publish?status=resolved' })
  },

  goToAdminCert() {
    wx.navigateTo({
      url: '/pages/admin-cert/admin-cert'
    })
  },

  goToAuth() {
    // 使用 globalData 中的认证状态而非可能来自 mock 的 user.status
    const app = getApp()
    const isAuth = app.globalData.isAuthenticated
    if (isAuth) {
      wx.showToast({
        title: '您已完成认证',
        icon: 'none'
      })
      return
    }
    wx.navigateTo({
      url: '/pages/auth/auth'
    })
  },

  goToMessages() {
    wx.navigateTo({
      url: '/pages/messages/messages'
    })
  },

  goToItemDetail(e) {
    const id = e.currentTarget.dataset.id
    // 后端返回的 id 是 Number，dataset 取到的是 String，需统一类型比较
    const item = this.data.myItems.find(i => String(i.id) === String(id))
    if (item) {
      wx.navigateTo({
        url: `/pages/detail/detail?id=${id}&type=${item.type}`
      })
    }
  },

  goToPublish() {
    openNewPublish()
  },

  editProfile() {
    if (this.data.profileEditorOpen || this.data.profileSaving) return
    this.profileSession = (this.profileSession || 0) + 1
    this.setData({ profileEditorOpen: true, profileDraft: this.data.user.nickname || '', profileError: '' })
  },

  onProfileDraft(e) {
    if (this.data.profileSaving) return
    this.setData({ profileDraft: e.detail.value, profileError: '' })
  },

  closeProfileEditor() {
    if (this.data.profileSaving) return
    this.profileSession = (this.profileSession || 0) + 1
    this.setData({ profileEditorOpen: false, profileDraft: '', profileError: '' })
  },

  saveProfile() {
    if (!this.data.profileEditorOpen || this.data.profileSaving) return
    const nickname = this.data.profileDraft.trim()
    if (!nickname || nickname.length > 50) {
      this.setData({ profileError: '昵称需为 1 到 50 字' })
      return
    }
    if (/(^|[^\d])1[3-9](?:[\s-]?\d){9}(?!\d)/.test(nickname)) {
      this.setData({ profileError: '昵称不能包含电话号码' })
      return
    }
    if (nickname === (this.data.user.nickname || '').trim()) {
      this.closeProfileEditor()
      return
    }
    const session = this.profileSession
    this.setData({ profileSaving: true, profileError: '' })
    authApi.updateProfile({ nickname }).then(res => {
      if (session !== this.profileSession) return
      if (!res || res.success !== true) throw new Error((res && res.message) || '修改失败')
      this.profileSession += 1
      this.setData({ profileEditorOpen: false, profileDraft: '', profileSaving: false, profileError: '' })
      wx.showToast({ title: '修改成功', icon: 'success' })
      this.loadUserInfo()
    }).catch(err => {
      if (session === this.profileSession) this.setData({ profileError: err.message || '修改失败，请重试' })
    }).finally(() => {
      if (session === this.profileSession) this.setData({ profileSaving: false })
    })
  },

  clearCache() {
    wx.showModal({
      title: '清除缓存',
      content: '确定要清除本地缓存吗？清除后将重新登录。',
      success: (res) => {
        if (res.confirm) {
          wx.clearStorageSync()
          this.profileSession = (this.profileSession || 0) + 1
          this.userRequestId = (this.userRequestId || 0) + 1
          this.unreadRequestId = (this.unreadRequestId || 0) + 1
          this.itemsRequestId = (this.itemsRequestId || 0) + 1
          this.setData({
            user: {}, isAuthenticated: false, isAdmin: false,
            certificationStatus: 'none', certificationLabel: '尚未完成校园认证',
            certificationActionLabel: '去认证', certificationStateClass: 'unauthenticated',
            unreadCount: null, notificationUnreadCount: null, conversationUnreadCount: null,
            myItems: [], publishCount: null, resolvedCount: null,
            error: '', unreadError: '', itemsError: '', isLoading: true,
            profileEditorOpen: false, profileDraft: '', profileSaving: false, profileError: ''
          })
          wx.showToast({
            title: '清除成功',
            icon: 'success'
          })
          const app = getApp()
          if (!app || !app.globalData) {
            this.setData({ isLoading: false, error: '登录功能暂不可用，请重启小程序' })
            return
          }
          app.globalData.userId = ''
          app.globalData.isAuthenticated = false
          app.globalData.isAdmin = false
          app.globalData.userInfo = {}
          if (app.login) {
            const pending = Promise.resolve().then(() => app.login())
            app.globalData.loginPromise = pending
            pending.then(() => {
              if (app.globalData.loginPromise !== pending) return
              this.loadUserInfo()
              this.loadUnreadCount()
              this.loadMyItems()
            }).catch(err => {
              if (app.globalData.loginPromise !== pending) return
              app.globalData.loginPromise = null
              this.setData({ isLoading: false, error: (err && err.message) || '重新登录失败，请重试' })
            })
          } else {
            this.setData({ isLoading: false, error: '登录功能暂不可用，请重启小程序' })
          }
        }
      }
    })
  }
})
