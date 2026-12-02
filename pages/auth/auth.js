import { authApi, uploadImage } from '../../utils/api.js'

Page({
  data: {
    formData: {
      realName: '',
      studentId: ''
    },
    cardPhotoAssetId: '',
    cardPhotoUrl: '',
    tempPhoto: '',  // 上传中的本地预览路径，不参与提交
    photoUploading: false,
    status: 'unauthorized',
    certificationStatus: 'none',
    statusLoading: true,
    statusError: '',
    isSubmitting: false
  },

  onShow() {
    this.loadUserStatus()
  },

  loadUserStatus() {
    const requestId = (this.statusRequestId || 0) + 1
    this.statusRequestId = requestId
    this.setData({ statusLoading: true, statusError: '' })
    authApi.getUser()
      .then(res => {
        if (requestId !== this.statusRequestId) return
        if (!res || !res.status) throw new Error('用户状态返回异常')
        const app = getApp()
        app.globalData.userId = res.id || ''
        app.globalData.isAuthenticated = res.status === 'authorized'
        app.globalData.isAdmin = res.role === 'admin'
        const certificationStatus = res.certificationStatus || 'none'
        const noLongerAccepting = res.status === 'authorized' || certificationStatus === 'pending'
        if (noLongerAccepting) {
          this.photoRequestId = (this.photoRequestId || 0) + 1
          if (this.data.photoUploading) wx.hideLoading()
        }
        this.setData({
          status: res.status,
          certificationStatus,
          statusLoading: false,
          ...(noLongerAccepting ? {
            cardPhotoAssetId: '', cardPhotoUrl: '', tempPhoto: '', photoUploading: false
          } : {}),
          formData: {
            realName: res.realName || '',
            studentId: res.studentId || ''
          }
        })
      })
      .catch(err => {
        if (requestId !== this.statusRequestId) return
        console.error('获取用户状态失败:', err)
        this.setData({ statusLoading: false, statusError: err.message || '获取认证状态失败' })
      })
  },

  onInput(e) {
    if (this.data.isSubmitting || this.data.statusLoading || this.data.statusError
      || this.data.certificationStatus === 'pending' || this.data.status === 'authorized') return
    const field = e.currentTarget.dataset.field
    this.setData({
      [`formData.${field}`]: e.detail.value
    })
  },

  chooseCardPhoto() {
    if (this.data.photoUploading || this.data.isSubmitting || this.data.statusLoading || this.data.statusError
      || this.data.certificationStatus === 'pending' || this.data.status === 'authorized') return
    const requestId = (this.photoRequestId || 0) + 1
    this.photoRequestId = requestId
    this.setData({ photoUploading: true })
    wx.showActionSheet({
      itemList: ['拍照', '从相册选择'],
      success: (res) => {
        if (requestId !== this.photoRequestId) return
        const sourceType = res.tapIndex === 0 ? ['camera'] : ['album']
        wx.chooseMedia({
          count: 1,
          mediaType: ['image'],
          sizeType: ['compressed'],
          sourceType: sourceType,
          success: (res) => {
            if (requestId !== this.photoRequestId) return
            const tempPath = res.tempFiles && res.tempFiles[0] && res.tempFiles[0].tempFilePath
            if (!tempPath) {
              this.setData({ photoUploading: false })
              wx.showToast({ title: '未获取到照片，请重试', icon: 'none' })
              return
            }
            // 本地路径只用于上传中的预览；认证提交始终只携带受控资产 ID。
            this.setData({ tempPhoto: tempPath, cardPhotoAssetId: '', cardPhotoUrl: '' })
            wx.showLoading({ title: '上传图片中...' })
            uploadImage(tempPath, 'certification')
              .then(asset => {
                if (requestId !== this.photoRequestId) return
                this.setData({ cardPhotoAssetId: asset.assetId, cardPhotoUrl: tempPath, tempPhoto: '' })
              })
              .catch(err => {
                if (requestId !== this.photoRequestId) return
                // 上传失败时清除预览，防止提交本地路径
                this.setData({ tempPhoto: '' })
                wx.showToast({ title: err.message || '图片上传失败', icon: 'none' })
              })
              .finally(() => {
                if (requestId !== this.photoRequestId) return
                this.setData({ photoUploading: false })
                wx.hideLoading()
              })
          },
          fail: (err) => {
            if (requestId !== this.photoRequestId) return
            this.setData({ photoUploading: false })
            console.log('选择图片失败:', err)
          }
        })
      },
      fail: () => {
        if (requestId === this.photoRequestId) this.setData({ photoUploading: false })
      }
    })
  },

  submitCertification() {
    if (this.data.photoUploading) {
      wx.showToast({ title: '照片正在上传，请稍后提交', icon: 'none' })
      return
    }
    if (this.data.isSubmitting || this.data.statusLoading || this.data.statusError
      || this.data.status === 'authorized' || this.data.certificationStatus === 'pending') return
    const { realName, studentId } = this.data.formData

    if (!realName.trim()) {
      wx.showToast({
        title: '请输入真实姓名',
        icon: 'none'
      })
      return
    }

    if (!studentId.trim()) {
      wx.showToast({
        title: '请输入学号',
        icon: 'none'
      })
      return
    }

    if (realName.trim().length > 100 || studentId.trim().length > 50) {
      wx.showToast({ title: '姓名最多100字，学号最多50字', icon: 'none' })
      return
    }

    if (!this.data.cardPhotoAssetId) {
      wx.showToast({
        title: '请上传校园卡照片',
        icon: 'none'
      })
      return
    }

    this.setData({ isSubmitting: true })

    const data = {
      realName: realName.trim(),
      studentId: studentId.trim(),
      cardPhotoAssetId: this.data.cardPhotoAssetId
    }

    authApi.certification(data)
      .then(res => {
        this.setData({ isSubmitting: false })
        if (res.success) {
          this.setData({ certificationStatus: 'pending' })
          wx.showToast({
            title: '提交成功，等待审核',
            icon: 'success'
          })
          setTimeout(() => {
            wx.navigateBack()
          }, 1500)
        } else {
          wx.showToast({
            title: res.message || '提交失败',
            icon: 'none'
          })
        }
      })
      .catch(err => {
        this.setData({ isSubmitting: false })
        wx.showToast({
          title: err.message || '提交失败',
          icon: 'none'
        })
      })
  },

  goBack() {
    wx.navigateBack()
  }
})
