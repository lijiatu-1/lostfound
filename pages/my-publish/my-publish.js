import { itemApi, resolveAssetUrl, cacheLocalItemPreview } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'
import { openNewPublish, openItemEditor } from '../../utils/publishNavigation.js'

Page({
  data: {
    currentTab: 'all',
    publishList: [],
    filteredList: [],
    error: '',
    loading: true,
    page: 1,
    total: null,
    hasMore: false,
    loadingMore: false,
    loadMoreError: '',
    handlingId: null,
    handlingAction: ''
  },

  onLoad(options) {
    if (options && options.status === 'resolved') this.setData({ currentTab: 'resolved' })
  },

  onShow() {
    this.loadPublishList()
  },

  onPullDownRefresh() {
    return this.loadPublishList().finally(() => wx.stopPullDownRefresh())
  },

  loadPublishList() {
    const requestId = (this.publishRequestId || 0) + 1
    this.publishRequestId = requestId
    this.setData({ loading: true, loadingMore: false, error: '', loadMoreError: '', hasMore: false })
    return this.fetchPublishPage(1, requestId)
  },

  loadMore() {
    if (this.data.loading || this.data.loadingMore || !this.data.hasMore) return
    this.setData({ loadingMore: true, loadMoreError: '' })
    return this.fetchPublishPage(this.data.page + 1, this.publishRequestId)
  },

  fetchPublishPage(page, requestId) {
    const params = { page, pageSize: 20 }
    if (this.data.currentTab !== 'all') params.status = this.data.currentTab
    return itemApi.getMyItems(params)
      .then(res => {
        if (requestId !== this.publishRequestId) return
        const list = Array.isArray(res) ? res : ((res && res.items) || [])
        const incoming = list.map(item => {
          item.timeAgo = formatTimeAgo(item.createdAt)
          const expires = item.expireAt ? new Date(item.expireAt).getTime() : NaN
          const expiredByTime = item.status === 'active' && (!Number.isFinite(expires) || expires <= Date.now())
          item.displayStatus = expiredByTime ? 'expired' : item.status
          item.canRenew = item.status === 'expired' || (item.status === 'active' &&
            (!Number.isFinite(expires) || expires <= Date.now() + 3 * 86400000))
          try {
            const images = Array.isArray(item.imageList) ? item.imageList : JSON.parse(item.images || '[]')
            item.image = images.length ? resolveAssetUrl(images[0]) : ''
          } catch (e) { item.image = '' }
          return item
        })
        const items = page === 1 ? incoming : this.data.publishList.concat(incoming)
        const total = res && !Array.isArray(res) && typeof res.total === 'number' ? res.total : null
        this.setData({
          publishList: items, filteredList: items, page, total,
          hasMore: total === null ? list.length === 20 : list.length > 0 && items.length < total,
          error: '', loadMoreError: '', loading: false, loadingMore: false
        })
      })
      .catch(err => {
        if (requestId !== this.publishRequestId) return
        console.error('加载我的发布失败:', err)
        if (page === 1) this.setData({ publishList: [], filteredList: [], page: 1, total: null,
          hasMore: false, loading: false, loadingMore: false, error: err.message || '加载失败，请重试' })
        else this.setData({ loadingMore: false, loadMoreError: err.message || '加载更多失败，请重试' })
      })
  },

  retry() { this.loadPublishList() },
  goPublish() {
    openNewPublish()
  },
  showAll() {
    if (this.data.currentTab === 'all') return
    this.setData({ currentTab: 'all' }, () => this.loadPublishList())
  },
  onItemImageError(e) {
    const { id, src } = e.currentTarget.dataset
    const update = change => {
      const map = list => list.map(item => String(item.id) === String(id) && item.image === src
        ? change(item) : item)
      this.setData({ publishList: map(this.data.publishList), filteredList: map(this.data.filteredList) })
    }
    update(item => ({ ...item, imageLoadFailed: true }))
    cacheLocalItemPreview(src).then(localPath => {
      update(item => ({ ...item, image: localPath, imageLoadFailed: false }))
    }).catch(() => {})
  },
  setTab(e) {
    const tab = e.currentTarget.dataset.tab
    this.setData({ currentTab: tab }, () => {
      this.loadPublishList()
    })
  },

  goToDetail(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({
      url: '/pages/detail/detail?id=' + id
    })
  },

  goApplications(e) {
    if (this.data.handlingId !== null || this.data.loading || this.data.error) return
    const id = e.currentTarget.dataset.id
    const item = this.data.publishList.find(post => String(post.id) === String(id))
    if (!item || item.displayStatus !== 'processing') return
    wx.navigateTo({ url: '/pages/applications/applications?itemId=' + item.id })
  },

  editItem(e) {
    const id = e.currentTarget.dataset.id
    if (this.data.handlingId !== null || this.data.loading || this.data.error) return
    const item = this.data.publishList.find(post => String(post.id) === String(id))
    if (!item || item.displayStatus !== 'active') return
    openItemEditor(item.id)
  },

  runListAction(e, action) {
    if (this.data.handlingId !== null || this.data.loading || this.data.error) return
    const id = e.currentTarget.dataset.id
    const item = this.data.publishList.find(post => String(post.id) === String(id))
    if (!item || (action === 'renew' && !item.canRenew)) return
    const deleting = action === 'delete'
    const actionText = deleting ? '删除' : '延期'
    this.setData({ handlingId: id, handlingAction: action })
    const unlock = () => this.setData({ handlingId: null, handlingAction: '' })
    wx.showModal({
      title: '确认' + actionText,
      content: deleting ? '确定要删除这条发布吗？' : '确定要延期7天吗？物品将重新变为进行中。',
      success: (res) => {
        if (!res.confirm) {
          unlock()
          return
        }
        const request = deleting ? itemApi.delete(id) : itemApi.renew(id)
        request.then(result => {
          if (result && result.success === false) throw new Error(result.message || actionText + '失败')
          wx.showToast({ title: actionText + '成功', icon: 'success' })
          this.loadPublishList()
        }).catch(err => {
          wx.showToast({ title: err.message || actionText + '失败', icon: 'none' })
        }).finally(unlock)
      },
      fail: unlock
    })
  },

  deleteItem(e) { this.runListAction(e, 'delete') },
  renewItem(e) {
    this.runListAction(e, 'renew')
  }
})
