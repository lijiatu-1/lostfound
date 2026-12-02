import { authApi } from './utils/api.js'
import { DEV_MOCK_CODE } from './utils/config.js'

App({
  globalData: {
    userId: '',
    isAuthenticated: false,
    isAdmin: false,
    userInfo: {},
    editItemId: null,
    publishType: null,
    publishNavigation: null,
    isRelogging: false,
    loginPromise: null  // 让其他页面可以等待登录完成
  },

  onLaunch() {
    const pending = this.login()
    this.globalData.loginPromise = pending
    pending.catch(() => {
      if (this.globalData.loginPromise === pending) this.globalData.loginPromise = null
    })
  },

  login() {
    return new Promise((resolve, reject) => {
      const loginWithCode = (code) => {
        authApi.login(code)
          .then(apiRes => {
            if (apiRes && apiRes.token) {
              wx.setStorageSync('token', apiRes.token)
              const user = apiRes.user || {}
              this.globalData.userId = user.id ? Number(user.id) : ''
              this.globalData.isAuthenticated = user.status === 'authorized'
              this.globalData.isAdmin = user.role === 'admin'
              resolve(apiRes)
            } else {
              reject(new Error('登录返回数据异常'))
            }
          })
          .catch(err => {
            console.error('登录失败:', err)
            reject(err)
          })
      }
      if (DEV_MOCK_CODE) {
        loginWithCode(DEV_MOCK_CODE)
        return
      }
      wx.login({
        success: (loginRes) => {
          if (loginRes.code) loginWithCode(loginRes.code)
          else {
            console.error('wx.login 失败:', loginRes.errMsg)
            reject(new Error(loginRes.errMsg))
          }
        },
        fail: (err) => {
          console.error('wx.login 失败:', err)
          reject(err)
        }
      })
    })
  }
})
