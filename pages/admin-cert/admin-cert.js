import { authApi, downloadPrivateAsset } from '../../utils/api.js'
import { formatTimeAgo } from '../../utils/formatTime.js'

Page({
  data: {
    certList: [],
    isLoading: true,
    error: '',
    reviewingId: null,
    reviewingAction: ''
  },

  onShow() {
    this.loadPendingList()
  },

  loadPendingList() {
    const requestId = (this.certRequestId || 0) + 1
    this.certRequestId = requestId
    this.setData({ isLoading: true, error: '' })
    return authApi.getPendingCertifications()
      .then(res => {
        if (requestId !== this.certRequestId) return
        // 后端返回 { certifications: [...] }，需要取 .certifications
        const list = ((res && res.certifications) || []).map(cert => {
          cert.timeAgo = formatTimeAgo(cert.createdAt)
          return cert
        })
        this.setData({ certList: list, isLoading: false, error: '' })
        list.forEach((cert, index) => {
          if (!/^[0-9]+$/.test(String(cert.cardPhoto || ''))) return
          downloadPrivateAsset(cert.cardPhoto).then(localPath => {
            if (requestId === this.certRequestId && this.data.certList[index]
                && this.data.certList[index].id === cert.id) {
              this.setData({ [`certList[${index}].cardLocalUrl`]: localPath })
            }
          }).catch(() => {
            if (requestId === this.certRequestId && this.data.certList[index]
                && this.data.certList[index].id === cert.id) {
              this.setData({ [`certList[${index}].cardError`]: '校园卡图片加载失败' })
            }
          })
        })
      })
      .catch(err => {
        if (requestId !== this.certRequestId) return
        console.error('加载认证列表失败:', err)
        this.setData({ certList: [], isLoading: false, error: err.message || '加载失败，请重试' })
      })
  },

  retry() { this.loadPendingList() },
  handleReview(e) {
    if (this.data.reviewingId !== null || this.data.isLoading || this.data.error) return
    const certId = e.currentTarget.dataset.id
    const action = e.currentTarget.dataset.action
    if (action !== 'accept' && action !== 'reject') return
    const cert = this.data.certList.find(item => String(item.id) === String(certId))
    if (!cert) return
    const actionText = action === 'accept' ? '通过' : '拒绝'
    if (action === 'accept') {
      if (!cert.cardLocalUrl) {
        wx.showToast({ title: '请先加载并核对校园卡图片', icon: 'none' })
        return
      }
    }

    this.setData({ reviewingId: certId, reviewingAction: action })
    const unlock = () => this.setData({ reviewingId: null, reviewingAction: '' })
    wx.showModal({
      title: '确认' + actionText,
      content: '确定要' + actionText + '该认证申请吗？',
      success: (res) => {
        if (!res.confirm) {
          unlock()
          return
        }
        authApi.reviewCertification(certId, { action })
          .then(result => {
            if (result.success) {
              wx.showToast({ title: actionText + '成功', icon: 'success' })
              this.loadPendingList()
            } else {
              wx.showToast({ title: result.message || '操作失败', icon: 'none' })
            }
          })
          .catch(err => {
            wx.showToast({ title: err.message || '操作失败', icon: 'none' })
          })
          .finally(unlock)
      },
      fail: unlock
    })
  }
})
