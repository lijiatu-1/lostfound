import { itemApi, resolveAssetUrl, cacheLocalItemPreview } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'
import { openNewPublish } from '../../utils/publishNavigation.js'

Page({
  data: {
    currentTab: 0,
    currentCategory: '',
    keyword: '',
    submittedKeyword: '',
    categories: [],
    items: [],
    filteredList: [],
    loading: true,
    error: '',
    isRefreshing: false,
    page: 1,
    total: null,
    hasMore: false,
    loadingMore: false,
    loadMoreError: ''
  },

  onLoad() {
    this.loadCategories()
  },

  onShow() {
    // 返回首页时重新获取列表，避免发布、结案或重新开放后显示旧状态。
    this.loadItems()
  },

  onPullDownRefresh() {
    this.setData({ isRefreshing: true })
    this.loadCategories()
    this.loadItems()
  },

  onRefresh() {
    this.setData({ isRefreshing: true })
    this.loadItems()
  },

  loadCategories() {
    itemApi.getCategories()
      .then(res => {
        const categories = res || []
        this.setData({ categories })
      })
      .catch(err => {
        console.error('加载分类失败:', err)
        this.setData({ categories: ['证件卡片', '电子产品', '服饰配件', '学习用品', '生活用品', '其他物品'] })
      })
  },

  loadItems() {
    const requestId = (this.itemsRequestId || 0) + 1
    this.itemsRequestId = requestId
    this.setData({ loading: true, loadingMore: false, error: '', loadMoreError: '', hasMore: false })
    return this.fetchItems(1, requestId)
  },

  loadMore() {
    if (this.data.loading || this.data.loadingMore || !this.data.hasMore) return
    this.setData({ loadingMore: true, loadMoreError: '' })
    return this.fetchItems(this.data.page + 1, this.itemsRequestId)
  },

  fetchItems(page, requestId) {
    const type = this.data.currentTab === 1 ? 'lost' : (this.data.currentTab === 2 ? 'found' : '')
    const params = { page, pageSize: 20 }
    if (type) params.type = type
    if (this.data.submittedKeyword) params.keyword = this.data.submittedKeyword
    if (this.data.currentCategory) params.category = this.data.currentCategory

    return itemApi.getItems(params)
      .then(res => {
        if (requestId !== this.itemsRequestId) return
        const list = Array.isArray(res) ? res : ((res && res.items) || [])
        const incoming = list.map(item => {
          if (item.createdAt) {
            item.timeAgo = formatTimeAgo(item.createdAt)
          }
          if (!item.imageList) {
            item.imageList = this.parseImages(item.images)
          }
          return item
        })
        const items = page === 1 ? incoming : this.data.items.concat(incoming)
        const total = res && !Array.isArray(res) && Number.isFinite(Number(res.total))
          ? Number(res.total) : null
        this.setData({
          items, filteredList: items, page, total,
          hasMore: total === null ? list.length === 20 : list.length > 0 && items.length < total,
          loading: false, loadingMore: false, isRefreshing: false,
          error: '', loadMoreError: ''
        })
      })
      .catch(err => {
        if (requestId !== this.itemsRequestId) return
        console.error('加载列表失败:', err)
        if (page === 1) {
          this.setData({ items: [], filteredList: [], page: 1, total: null, hasMore: false,
            loading: false, loadingMore: false, isRefreshing: false, error: err.message || '加载失败，请重试' })
        } else {
          this.setData({ loadingMore: false, loadMoreError: err.message || '加载更多失败，请重试' })
        }
      })
      .finally(() => {
        if (page === 1 && requestId === this.itemsRequestId) wx.stopPullDownRefresh()
      })
  },

  parseImages(images) {
    if (!images) return []
    try {
      const parsed = JSON.parse(images)
      return Array.isArray(parsed) ? parsed.map(resolveAssetUrl).filter(Boolean) : []
    } catch (e) {
      return []
    }
  },

  onItemImageError(e) {
    const { id, src } = e.currentTarget.dataset
    const updateMatching = change => list => list.map(item => (
      String(item.id) === String(id) && item.imageList && item.imageList[0] === src
        ? change(item) : item
    ))
    const update = change => {
      const map = updateMatching(change)
      this.setData({ items: map(this.data.items), filteredList: map(this.data.filteredList) })
    }
    update(item => ({ ...item, imageLoadFailed: true }))
    cacheLocalItemPreview(src).then(localPath => {
      update(item => ({ ...item, imageList: [localPath, ...item.imageList.slice(1)], imageLoadFailed: false }))
    }).catch(() => {})
  },

  switchTab(e) {
    const tab = parseInt(e.currentTarget.dataset.tab)
    this.setData({ currentTab: tab }, () => {
      this.loadItems()
    })
  },

  switchCategory(e) {
    const category = e.currentTarget.dataset.category
    this.setData({ currentCategory: category }, () => {
      this.loadItems()
    })
  },

  onSearchInput(e) {
    this.setData({ keyword: e.detail.value })
  },

  onSearchConfirm(e) {
    const keyword = e && e.detail && typeof e.detail.value === 'string'
      ? e.detail.value : this.data.keyword
    this.setData({ keyword, submittedKeyword: keyword.trim() })
    return this.loadItems()
  },

  clearSearch() {
    this.setData({ keyword: '', submittedKeyword: '' }, () => {
      this.loadItems()
    })
  },

  filterItems() {
    const keyword = this.data.submittedKeyword ? this.data.submittedKeyword.toLowerCase() : ''
    let list = [...this.data.items]

    if (this.data.currentTab === 1) {
      list = list.filter(item => item.type === 'lost')
    } else if (this.data.currentTab === 2) {
      list = list.filter(item => item.type === 'found')
    }

    if (keyword) {
      list = list.filter(item =>
        (item.title || '').toLowerCase().includes(keyword) ||
        (item.locationName || '').toLowerCase().includes(keyword)
      )
    }

    this.setData({ filteredList: list })
  },

  goToDetail(e) {
    wx.navigateTo({
      url: '/pages/detail/detail?id=' + e.currentTarget.dataset.id
    })
  },

  goToPublish(e) {
    const type = e && e.currentTarget && e.currentTarget.dataset.type
    openNewPublish(type)
  }
})
