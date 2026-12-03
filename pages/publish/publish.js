import { itemApi, uploadImage, aiApi, resolveAssetUrl, cacheLocalItemPreview } from '../../utils/api.js'

const DEFAULT_CATEGORIES = ['证件卡片', '电子产品', '服饰配件', '学习用品', '生活用品', '其他物品']

Page({
  data: {
    type: 'lost',
    imageAssets: [],
    imagesTouched: false,
    hasLegacyImages: false,
    imageUploading: false,
    aiLoading: false,
    aiConfirming: false,
    aiError: '',
    aiNotice: '',
    submitting: false,
    editMode: false,
    editId: null,
    editLoading: false,
    editLoadError: '',
    categories: DEFAULT_CATEGORIES,
    selectedCategory: '其他物品',
    tagsInput: '',
    formError: '',
    formData: {
      title: '',
      location: '',
      description: ''
    }
  },

  onLoad(options) {
    this.loadCategories()
    this.activateEdit(options.id)
  },

  onShow() {
    // A tab page is not reloaded after switchTab.  Detail stores the target
    // briefly in globalData so editing still works without leaking an ID into
    // the next normal publish session.
    const app = getApp()
    app.globalData.publishNavigation = null
    const modeRequest = (this.publishModeRequest || 0) + 1
    this.publishModeRequest = modeRequest
    const requestedType = app.globalData.publishType
    if (requestedType === 'lost' || requestedType === 'found') {
      app.globalData.publishType = null
      app.globalData.editItemId = null
      if (!this.data.editMode) {
        this.setData({ type: requestedType })
        return
      }
      const revision = this.formRevision || 0
      wx.showModal({
        title: '开始新发布',
        content: '当前仍在编辑已有物品。开始新发布将放弃当前编辑草稿，是否继续？',
        confirmText: '开始新发布',
        success: res => {
          if (!res.confirm || modeRequest !== this.publishModeRequest
              || revision !== (this.formRevision || 0)) return
          if (this.data.imageUploading || this.data.aiLoading || this.data.submitting) wx.hideLoading()
          this.resetForm()
          this.setData({ type: requestedType })
        },
        fail: () => {
          if (modeRequest === this.publishModeRequest && revision === (this.formRevision || 0)) {
            wx.showToast({ title: '未切换，编辑草稿已保留', icon: 'none' })
          }
        }
      })
      return
    }
    const requestedEdit = app.globalData.editItemId
    app.globalData.editItemId = null
    this.activateEdit(requestedEdit)
  },

  activateEdit(id) {
    if (!id || String(id) === String(this.data.editId)) return
    if (this.data.imageUploading || this.data.aiLoading || this.data.submitting) wx.hideLoading()
    this.formRevision = (this.formRevision || 0) + 1
    getApp().globalData.editItemId = null
    this.setData({
      editMode: true,
      editId: id,
      editLoading: true,
      editLoadError: '',
      imageAssets: [],
      imagesTouched: false,
      hasLegacyImages: false,
      imageUploading: false,
      aiLoading: false,
      aiConfirming: false,
      aiError: '',
      aiNotice: '',
      submitting: false,
      tagsInput: '',
      formError: '',
      formData: { title: '', location: '', description: '' }
    })
    wx.setNavigationBarTitle({ title: '编辑物品' })
    this.loadItemForEdit(id)
  },

  resetForm() {
    this.formRevision = (this.formRevision || 0) + 1
    this.setData({
      type: 'lost',
      imageAssets: [],
      imagesTouched: false,
      hasLegacyImages: false,
      selectedCategory: '其他物品',
      tagsInput: '',
      formError: '',
      formData: { title: '', location: '', description: '' },
      editMode: false,
      editId: null,
      editLoading: false,
      editLoadError: '',
      submitting: false,
      imageUploading: false,
      aiLoading: false,
      aiConfirming: false,
      aiError: '',
      aiNotice: ''
    })
    wx.setNavigationBarTitle({ title: '失物发布' })
  },

  loadItemForEdit(id) {
    const requestId = (this.editRequestId || 0) + 1
    const revision = this.formRevision || 0
    this.editRequestId = requestId
    this.setData({ editLoading: true, editLoadError: '' })
    itemApi.getItem(id)
      .then((res) => {
        if (requestId !== this.editRequestId || revision !== (this.formRevision || 0)) return
        if (!res) throw new Error('未找到该物品')
        this.setData({
          type: res.type || 'lost',
          imageAssets: this.normalizeImageAssets(res),
          imagesTouched: false,
          hasLegacyImages: this.hasLegacyImages(res),
          selectedCategory: res.category || '其他物品',
          tagsInput: this.normalizeTags(res.tags).join('、'),
          formData: {
            title: res.title || '',
            location: res.locationName || '',
            description: res.description || ''
          },
          editLoading: false,
          editLoadError: ''
        })
      })
      .catch((err) => {
        if (requestId !== this.editRequestId || revision !== (this.formRevision || 0)) return
        this.setData({ editLoading: false, editLoadError: err.message || '加载失败，请重试' })
      })
  },

  retryEdit() { if (this.data.editId) this.loadItemForEdit(this.data.editId) },

  imageReferences(item) {
    let source = item.imageAssets || item.imageAssetIds || item.images || []
    if (typeof source === 'string') {
      try { source = JSON.parse(source) } catch (e) { source = [] }
    }
    return Array.isArray(source) ? source : []
  },

  assetIdFromReference(reference) {
    const value = reference && typeof reference === 'object'
      ? reference.assetId || reference.id : reference
    return /^[1-9][0-9]*$/.test(String(value)) ? String(value) : ''
  },

  normalizeImageAssets(item) {
    return this.imageReferences(item).map(reference => {
      const assetId = this.assetIdFromReference(reference)
      return assetId ? { assetId, url: resolveAssetUrl(assetId) } : null
    }).filter(Boolean)
  },

  onImagePreviewError(e) {
    const { assetId, src } = e.currentTarget.dataset
    const revision = this.formRevision || 0
    const update = change => {
      if (revision !== (this.formRevision || 0)) return
      this.setData({ imageAssets: this.data.imageAssets.map(asset =>
        asset.assetId === String(assetId) && asset.url === src ? change(asset) : asset) })
    }
    update(asset => ({ ...asset, previewFailed: true }))
    cacheLocalItemPreview(src).then(localPath => {
      update(asset => ({ ...asset, url: localPath, previewFailed: false }))
    }).catch(() => {})
  },

  hasLegacyImages(item) {
    return !!item.legacyImagesPresent || this.imageReferences(item).some(reference => !this.assetIdFromReference(reference))
  },

  normalizeTags(tags) {
    if (!tags) return []
    if (Array.isArray(tags)) return tags
    try {
      const result = JSON.parse(tags)
      return Array.isArray(result) ? result : []
    } catch (e) {
      return String(tags).split(/[，,、\s]+/).filter(Boolean)
    }
  },

  loadCategories() {
    itemApi.getCategories()
      .then((res) => {
        const categories = Array.isArray(res) ? res : (res && res.categories) || []
        if (categories.length) this.setData({ categories })
      })
      .catch((err) => {
        // Categories are local form labels, not a substitute for missing item
        // data.  The request failure remains visible to the user.
        wx.showToast({ title: err.message || '分类加载失败', icon: 'none' })
      })
  },

  selectCategory(e) {
    if (this.data.submitting || this.data.aiLoading) return
    this.setData({ selectedCategory: e.currentTarget.dataset.category })
  },

  switchType() {
    if (this.data.editMode || this.data.submitting || this.data.aiLoading) return
    this.setData({ type: this.data.type === 'lost' ? 'found' : 'lost' })
  },

  onInput(e) {
    if (this.data.submitting || this.data.aiLoading) return
    const field = e.currentTarget.dataset.field
    this.setData({ ['formData.' + field]: e.detail.value, formError: '' })
  },

  onTagsInput(e) {
    if (this.data.submitting || this.data.aiLoading) return
    this.setData({ tagsInput: e.detail.value, formError: '' })
  },

  chooseImage() {
    if (this.data.imageUploading || this.data.aiLoading || this.data.submitting) return
    const revision = this.formRevision || 0
    const remaining = 9 - this.data.imageAssets.length
    if (remaining <= 0) {
      wx.showToast({ title: '最多上传9张图片', icon: 'none' })
      return
    }

    this.setData({ imageUploading: true, aiError: '', aiNotice: '' })
    wx.showActionSheet({
      itemList: ['拍照', '从相册选择'],
      success: (selection) => {
        if (revision !== (this.formRevision || 0)) return
        const sourceType = selection.tapIndex === 0 ? ['camera'] : ['album']
        wx.chooseMedia({
          count: remaining,
          mediaType: ['image'],
          sizeType: ['compressed'],
          sourceType,
          success: (media) => {
            if (revision !== (this.formRevision || 0)) return
            const tempPaths = (Array.isArray(media.tempFiles) ? media.tempFiles : [])
              .map(file => file.tempFilePath).filter(Boolean)
            if (!tempPaths.length) {
              this.setData({ imageUploading: false })
              wx.showToast({ title: '未获取到照片，请重试', icon: 'none' })
              return
            }
            wx.showLoading({ title: '上传图片中...' })
            let uploadError = ''
            Promise.allSettled(tempPaths.map((path) => uploadImage(path, 'item')))
              .then((results) => {
                if (revision !== (this.formRevision || 0)) return
                const uploaded = results.filter((result) => result.status === 'fulfilled').map((result) => result.value)
                const failed = results.length - uploaded.length
                this.setData({
                  imageAssets: this.data.imageAssets.concat(uploaded),
                  imagesTouched: this.data.imagesTouched || uploaded.length > 0
                })
                if (failed) uploadError = uploaded.length ? '部分图片上传失败' : '图片上传失败'
              })
              .finally(() => {
                if (revision !== (this.formRevision || 0)) return
                this.setData({ imageUploading: false })
                wx.hideLoading()
                if (uploadError) wx.showToast({ title: uploadError, icon: 'none' })
              })
          },
          fail: () => {
            if (revision === (this.formRevision || 0)) this.setData({ imageUploading: false })
          }
        })
      },
      fail: () => {
        if (revision === (this.formRevision || 0)) this.setData({ imageUploading: false })
      }
    })
  },

  deleteImage(e) {
    if (this.data.imageUploading || this.data.aiLoading || this.data.submitting) return
    const imageAssets = this.data.imageAssets.slice()
    imageAssets.splice(Number(e.currentTarget.dataset.index), 1)
    this.setData({ imageAssets, imagesTouched: true, aiError: '', aiNotice: '' })
  },

  aiRecognize() {
    if (!this.data.imageAssets.length || this.data.imageUploading || this.data.aiLoading
      || this.data.aiConfirming || this.data.submitting) return
    const selectedAssetId = this.data.imageAssets[0].assetId
    const revision = this.formRevision || 0
    const { title, description } = this.data.formData
    const overwrite = title.trim() || description.trim()
    const confirmationId = (this.aiConfirmationId || 0) + 1
    this.aiConfirmationId = confirmationId
    let settled = false
    // Platform callbacks can arrive late or more than once. A confirmation
    // authorizes at most one request and cannot affect a newer draft/dialog.
    const settle = () => {
      if (settled) return false
      settled = true
      if (confirmationId !== this.aiConfirmationId || revision !== (this.formRevision || 0)) return false
      this.setData({ aiConfirming: false })
      return true
    }
    const fail = () => {
      if (!settle()) return
      this.setData({ aiError: '无法打开识图确认窗口，未向通义千问（阿里云百炼）发送照片。草稿已保留，请稍后再试或手动填写。', aiNotice: '' })
    }
    this.setData({ aiConfirming: true, aiError: '', aiNotice: '' })
    try {
      wx.showModal({
        title: '确认 AI 识图',
        content: '将把你选择的第一张物品照片发送给通义千问（阿里云百炼）识别，默认每人每天最多 5 次。'
          + (overwrite ? '识别结果会覆盖已填写的标题和描述。' : '识别后请检查并补充信息。'),
        confirmText: '同意识图',
        success: (modal) => {
          if (!settle() || !modal.confirm) return
          if (!this.data.imageAssets[0] || String(this.data.imageAssets[0].assetId) !== String(selectedAssetId)) {
            wx.showToast({ title: '照片已变化，请重新确认识图', icon: 'none' })
            return
          }
          this.doAiRecognize(selectedAssetId)
        },
        fail
      })
    } catch (e) {
      fail()
    }
  },

  doAiRecognize(expectedAssetId) {
    const firstAssetId = this.data.imageAssets[0] && this.data.imageAssets[0].assetId
    if (!firstAssetId || String(firstAssetId) !== String(expectedAssetId)
      || this.data.aiLoading || this.data.imageUploading || this.data.submitting) return
    const revision = this.formRevision || 0
    let errorMessage = ''
    let notice = ''
    this.setData({ aiLoading: true, aiError: '', aiNotice: '' })
    wx.showLoading({ title: 'AI识别中...' })
    return aiApi.recognize(firstAssetId)
      .then((res) => {
        if (revision !== (this.formRevision || 0)) return
        if (!res || res.success === false) throw new Error((res && res.message) || '识别失败')
        const update = {}
        if (res.title) update['formData.title'] = res.title
        if (res.description) update['formData.description'] = res.description
        if (res.category) update.selectedCategory = res.category
        this.setData(update)
        notice = '识别成功，已填写标题、描述和分类，请检查并补充信息。'
      })
      .catch((err) => {
        if (revision !== (this.formRevision || 0)) return
        errorMessage = err.reasonCode === 'AI_DAILY_LIMIT_REACHED'
          ? '今日识别次数已用完，请明天再试，或继续手动填写。'
          : err.code === 'REQUEST_TIMEOUT'
            ? '识别请求超时，照片和已填写内容已保留。请稍后手动重试，或继续手动填写。'
            : (err.message || '识别失败，请稍后重试')
      })
      .finally(() => {
        if (revision !== (this.formRevision || 0)) return
        this.setData({ aiLoading: false, aiError: errorMessage, aiNotice: notice })
        // Loading and toast share a platform overlay. Hide loading first so feedback survives.
        wx.hideLoading()
        wx.showToast({ title: errorMessage ? '识别未完成，请查看下方提示' : '识别成功，请核对信息', icon: 'none' })
      })
  },

  manualTags() {
    return [...new Set(this.data.tagsInput.split(/[，,、\s]+/).map(tag => tag.trim()).filter(Boolean))]
  },

  getTags(title, description) {
    const manualTags = this.manualTags()
    if (manualTags.length) return manualTags
    const keywords = ['耳机', '手机', '钱包', '钥匙', '学生证', '校园卡', '电脑', '书籍', '雨伞', '充电宝', '水杯', '书包', '眼镜', '手表', '充电器', '数据线']
    const tags = keywords.filter((keyword) => title.includes(keyword) || description.includes(keyword))
    return tags.length ? tags.slice(0, 10) : ['其他']
  },

  formValidationError(title, location, description) {
    if (!title.trim() || !location.trim() || !description.trim()) return '请完整填写物品名称、地点和描述'
    if (title.trim().length > 100) return '物品名称最多 100 字'
    if (location.trim().length > 255) return '地点最多 255 字'
    if (description.trim().length > 500) return '描述最多 500 字'
    const manualTags = this.manualTags()
    if (manualTags.length > 10 || manualTags.some(tag => tag.length > 30)) {
      return '标签最多 10 个，每个最多 30 字'
    }
    const phone = /(^|[^\d])1[3-9](?:[\s-]?\d){9}(?!\d)/
    if ([title, location, description, ...manualTags].some(value => phone.test(value))) {
      return '公开信息请勿填写电话，请通过申请和私信联系'
    }
    return ''
  },

  showFormError(message) {
    this.setData({ formError: message }, () => {
      wx.pageScrollTo({ scrollTop: 100000, duration: 200 })
    })
  },

  submitForm() {
    const { title, location, description } = this.data.formData
    if (this.data.submitting || this.data.editLoading || this.data.editLoadError) return
    if (this.data.imageUploading) {
      wx.showToast({ title: '图片正在上传中...', icon: 'none' })
      return
    }
    if (this.data.aiLoading) {
      wx.showToast({ title: '请等待 AI 识别完成', icon: 'none' })
      return
    }
    const validationError = this.formValidationError(title, location, description)
    if (validationError) {
      this.showFormError(validationError)
      wx.showToast({ title: '请检查表单', icon: 'none' })
      return
    }

    const wasEditing = this.data.editMode
    const editedId = this.data.editId
    const revision = this.formRevision || 0
    const data = {
      title: title.trim(),
      description: description.trim(),
      locationName: location.trim(),
      category: this.data.selectedCategory,
      tags: this.getTags(title, description)
    }
    if (!wasEditing || this.data.imagesTouched) {
      data.imageAssetIds = this.data.imageAssets.map((asset) => asset.assetId)
    }
    if (!wasEditing) data.type = this.data.type

    this.setData({ submitting: true, formError: '' })
    wx.showLoading({ title: wasEditing ? '保存中...' : '发布中...' })
    const request = wasEditing ? itemApi.update(this.data.editId, data) : itemApi.publish(data)
    let failureMessage = ''
    request
      .then((res) => {
        if (revision !== (this.formRevision || 0)) return
        if (res && res.success === false) throw new Error(res.message || '操作失败')
        wx.hideLoading()
        this.resetForm()
        wx.showToast({ title: wasEditing ? '保存成功' : '发布成功', icon: 'success' })
        const nextRevision = this.formRevision
        setTimeout(() => {
          if (nextRevision !== this.formRevision) return
          if (wasEditing) {
            wx.switchTab({
              url: '/pages/mine/mine',
              success: () => setTimeout(() => wx.navigateTo({ url: '/pages/detail/detail?id=' + editedId }), 100)
            })
          }
          else wx.switchTab({ url: '/pages/index/index' })
        }, 700)
      })
      .catch((err) => {
        if (revision === (this.formRevision || 0)) {
          failureMessage = err.message || '操作失败，请重试'
          this.showFormError(failureMessage)
        }
      })
      .finally(() => {
        if (revision !== (this.formRevision || 0)) return
        this.setData({ submitting: false })
        wx.hideLoading()
        if (failureMessage) wx.showToast({ title: '提交失败，请重试', icon: 'none' })
      })
  }
})
