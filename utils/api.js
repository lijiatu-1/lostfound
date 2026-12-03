import { API_BASE_URL, IS_API_CONFIGURED, MINI_PROGRAM_ENV } from './config.js'

function apiNotConfiguredError() {
  return { code: 'API_NOT_CONFIGURED', message: '服务地址尚未配置，请联系管理员' }
}

function getErrorMessage(payload, fallback) {
  const message = payload && typeof payload === 'object'
    ? payload.message || payload.error : payload
  if (typeof message !== 'string') return fallback
  const trimmed = message.trim()
  // Do not render proxy HTML, structured diagnostics or unbounded payloads.
  return trimmed && trimmed.length <= 200 && !/[<>\u0000-\u001f\u007f]/.test(trimmed)
    ? trimmed : fallback
}

function invalidResponseError() {
  return { code: 'INVALID_RESPONSE', message: '服务返回数据异常，请稍后重试' }
}

function isRecord(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

function requireResponse(pending, valid) {
  return pending.then(value => {
    if (!valid(value)) throw invalidResponseError()
    return value
  })
}

function recordsResponse(field, allowArray = false) {
  return value => {
    const list = field === null || (allowArray && Array.isArray(value))
      ? value : isRecord(value) ? value[field] : null
    return Array.isArray(list) && list.every(isRecord)
  }
}

function networkError(error) {
  if (error && typeof error.errMsg === 'string' && /timeout/i.test(error.errMsg)) {
    return { code: 'REQUEST_TIMEOUT', message: '请求超时，请稍后重试' }
  }
  return { code: 'NETWORK_ERROR', message: '连接服务失败，请检查网络或稍后重试' }
}

const AI_PROVIDER_REASONS = new Set([
  'AI_PROVIDER_TIMEOUT', 'AI_PROVIDER_UNAVAILABLE', 'AI_PROVIDER_BUSY', 'AI_PROVIDER_REJECTED',
  'AI_RESULT_INVALID', 'AI_RESULT_INCOMPLETE', 'AI_RECOGNITION_FAILED', 'AI_PROVIDER_RATE_LIMITED',
  'AI_PROVIDER_QUOTA_EXCEEDED', 'AI_PROVIDER_ACCOUNT_UNAVAILABLE', 'AI_PROVIDER_RESTRICTED'
])

function aiReasonCode(url, status, payload) {
  if (url !== '/ai/recognize' || !isRecord(payload)) return ''
  if (status === 429 && payload.code === 'AI_DAILY_LIMIT_REACHED') return payload.code
  return status === 502 && AI_PROVIDER_REASONS.has(payload.code) ? payload.code : ''
}

function sessionChangedError() {
  return { code: 'SESSION_CHANGED', message: '登录状态已更新，请重试' }
}

function afterLogin(send, reject) {
  const app = getApp()
  const pending = app && app.globalData && app.globalData.loginPromise
  if (pending && typeof pending.then === 'function') {
    pending.then(send).catch(err => reject({
      code: 'LOGIN_FAILED', message: (err && err.message) || '登录失败，请重试'
    }))
  } else {
    send()
  }
}

function sessionExpired(url) {
  wx.removeStorageSync('token')
  const app = getApp()
  if (app) {
    app.globalData.userId = ''
    app.globalData.isAuthenticated = false
    app.globalData.isAdmin = false
    if (url !== '/auth/login' && app.login && !app.globalData.isRelogging) {
      app.globalData.isRelogging = true
      const pending = app.login()
      app.globalData.loginPromise = pending
      pending.then(() => {
        app.globalData.isRelogging = false
      }).catch(() => {
        app.globalData.isRelogging = false
        if (app.globalData.loginPromise === pending) app.globalData.loginPromise = null
      })
    }
  }
  return { code: 'UNAUTHORIZED', message: '登录已过期，请重试' }
}

function isPublicRead(url, method) {
  return method === 'GET' && (
    /^\/items(?:\/categories|\/[0-9]+)?(?:\?|$)/.test(url) ||
    /^\/comments\/item\/[0-9]+(?:\?|$)/.test(url)
  )
}

export function resolveAssetUrl(value) {
  if (!value) return ''
  if (!IS_API_CONFIGURED) return ''
  const origin = API_BASE_URL.replace(/\/api$/, '')
  if (/^https?:\/\//i.test(value)) {
    return value.startsWith(origin + '/api/assets/') ? value : ''
  }
  if (/^\/api\/assets\/[0-9]+\/content$/.test(value)) return origin + value
  return /^[0-9]+$/.test(String(value)) ? origin + '/api/assets/' + encodeURIComponent(value) + '/content' : ''
}

const localItemPreviewRequests = new Map()

// The current simulator refuses HTTP in <image>, although wx.request can use
// the local development API. This path is never used for trial/release builds.
export function cacheLocalItemPreview(url) {
  const match = /^http:\/\/(?:localhost|127\.0\.0\.1):\d+\/api\/assets\/([1-9][0-9]*)\/content$/.exec(url || '')
  if (MINI_PROGRAM_ENV !== 'develop' || !match || !url.startsWith(API_BASE_URL + '/assets/')
    || !wx.env || !wx.env.USER_DATA_PATH || !wx.getFileSystemManager) {
    return Promise.reject(new Error('仅本地开发图片支持预览回退'))
  }
  if (localItemPreviewRequests.has(url)) return localItemPreviewRequests.get(url)

  const pending = new Promise((resolve, reject) => {
    wx.request({
      url,
      method: 'GET',
      responseType: 'arraybuffer',
      success: res => {
        const bytes = res && res.data
        const headers = (res && res.header) || {}
        const contentType = String(headers['Content-Type'] || headers['content-type'] || '').split(';')[0].toLowerCase()
        const extensions = { 'image/jpeg': 'jpg', 'image/png': 'png', 'image/gif': 'gif' }
        if (res.statusCode !== 200 || !(bytes instanceof ArrayBuffer) || bytes.byteLength === 0
          || bytes.byteLength > 5 * 1024 * 1024 || !extensions[contentType]) {
          reject(new Error('本地图片读取失败'))
          return
        }
        try {
          const filePath = `${wx.env.USER_DATA_PATH}/lostp-item-preview-${match[1]}.${extensions[contentType]}`
          wx.getFileSystemManager().writeFile({
            filePath,
            data: bytes,
            success: () => resolve(filePath),
            fail: () => reject(new Error('本地图片保存失败'))
          })
        } catch (error) {
          reject(new Error('本地图片保存失败'))
        }
      },
      fail: () => reject(new Error('本地图片读取失败'))
    })
  }).catch(error => {
    localItemPreviewRequests.delete(url)
    throw error
  })
  localItemPreviewRequests.set(url, pending)
  return pending
}

function request(url, method = 'GET', data, { timeout } = {}) {
  return new Promise((resolve, reject) => {
    if (!IS_API_CONFIGURED) {
      reject(apiNotConfiguredError())
      return
    }

    const send = () => {
      const token = wx.getStorageSync('token')
      wx.request({
        url: API_BASE_URL + url,
        method,
        data,
        ...(timeout ? { timeout } : {}),
        header: {
          'Content-Type': 'application/json',
          Authorization: token ? 'Bearer ' + token : ''
        },
        success: (res) => {
          if (url !== '/auth/login' && !isPublicRead(url, method)
            && token !== wx.getStorageSync('token')) {
            reject(sessionChangedError())
            return
          }
          if (res.statusCode >= 200 && res.statusCode < 300) {
            if (!isRecord(res.data) && !Array.isArray(res.data)) {
              reject(invalidResponseError())
              return
            }
            if (isRecord(res.data) && res.data.success === false) {
              reject({ code: 'BUSINESS_ERROR', message: getErrorMessage(res.data, '请求失败') })
              return
            }
            resolve(res.data)
            return
          }

          if (res.statusCode === 401) {
            reject(sessionExpired(url))
            return
          }

          const error = { code: res.statusCode, message: getErrorMessage(res.data, '请求失败') }
          const reason = aiReasonCode(url, res.statusCode, res.data)
          if (reason) error.reasonCode = reason
          reject(error)
        },
        fail: (error) => {
          reject(networkError(error))
        }
      })
    }

    if (url === '/auth/login' || isPublicRead(url, method)) {
      send()
      return
    }
    afterLogin(send, reject)
  })
}

function buildQuery(params) {
  if (!params) return ''
  const parts = []
  Object.keys(params).forEach((key) => {
    const value = params[key]
    if (value !== undefined && value !== null && value !== '') {
      parts.push(encodeURIComponent(key) + '=' + encodeURIComponent(value))
    }
  })
  return parts.length ? '?' + parts.join('&') : ''
}

function get(url, params) { return request(url + buildQuery(params), 'GET') }
function post(url, data) { return request(url, 'POST', data) }
function put(url, data) { return request(url, 'PUT', data) }
function del(url) { return request(url, 'DELETE') }

export const authApi = {
  login: (code) => post('/auth/login', { code }),
  getUser: () => get('/auth/user'),
  certification: (data) => post('/auth/certification', data),
  updateProfile: (data) => post('/auth/profile', data),
  getPendingCertifications: () => requireResponse(get('/auth/certifications/pending'), recordsResponse('certifications')),
  reviewCertification: (id, data) => post('/auth/certification/' + id + '/review', data)
}

export const itemApi = {
  getItems: (params) => requireResponse(get('/items', params), recordsResponse('items', true)),
  getItem: (id) => get('/items/' + id),
  getCategories: () => requireResponse(get('/items/categories'), value =>
    Array.isArray(value) && value.every(category => typeof category === 'string' && category.trim())),
  publish: (data) => post('/items', data),
  update: (id, data) => put('/items/' + id, data),
  delete: (id) => del('/items/' + id),
  getMyItems: (params) => requireResponse(get('/items/my', params), recordsResponse('items', true)),
  resolve: (id) => post('/items/' + id + '/resolve'),
  reopen: (id) => post('/items/' + id + '/reopen'),
  renew: (id) => post('/items/' + id + '/renew')
}

export const applicationApi = {
  // Application kind is derived by the server from the item type.
  apply: ({ itemId, content }) => post('/applications', { itemId, content }),
  getByItem: (itemId) => requireResponse(get('/applications/item/' + itemId), recordsResponse(null)),
  getMyApplications: () => requireResponse(get('/applications/my'), recordsResponse(null)),
  getMineForItem: (itemId) => get('/applications/my/item/' + itemId),
  handle: (id, action) => post('/applications/' + id + '/handle', { action })
}

export const conversationApi = {
  getConversations: () => requireResponse(get('/conversations'), recordsResponse('conversations')),
  getMessages: (id, params) => requireResponse(get('/conversations/' + id + '/messages', params), value =>
    recordsResponse('messages')(value) && isRecord(value.conversation)),
  sendMessage: (id, content) => post('/conversations/' + id + '/messages', { content }),
  markRead: (id, messageId) => post('/conversations/' + id + '/read', { messageId })
}

export const messageApi = {
  getMessages: (params) => requireResponse(get('/messages', params), recordsResponse('messages', true)),
  // The backend aggregates system-notification and conversation unread counts.
  getUnreadCount: () => get('/messages/count'),
  markRead: (id) => post('/messages/' + id + '/read'),
  markAllRead: (maxId) => post('/messages/read-all', { maxId })
}

export const commentApi = {
  getByItem: (itemId) => requireResponse(get('/comments/item/' + itemId), recordsResponse(null)),
  add: (data) => post('/comments', data),
  delete: (id) => del('/comments/' + id)
}

export const aiApi = {
  // One explicit click sends one request; never automatically retry a quota-consuming operation.
  recognize: (assetId) => requireResponse(request('/ai/recognize', 'POST', { assetId }, { timeout: 45000 }), value =>
    isRecord(value) && value.success === true
    && typeof value.title === 'string' && value.title.trim().length > 0 && value.title.length <= 100
    && typeof value.description === 'string' && value.description.trim().length > 0 && value.description.length <= 500
    && ['证件卡片', '电子产品', '服饰配件', '学习用品', '生活用品', '其他物品'].includes(value.category))
}

export function uploadImage(filePath, purpose = 'item') {
  return new Promise((resolve, reject) => {
    if (!IS_API_CONFIGURED) {
      reject(apiNotConfiguredError())
      return
    }

    const send = () => {
      const token = wx.getStorageSync('token')
      if (!token) {
        reject({ code: 'UNAUTHORIZED', message: '请先登录后重试' })
        return
      }
      wx.uploadFile({
        url: API_BASE_URL + '/assets',
        filePath,
        name: 'file',
        formData: { purpose },
        header: { Authorization: token ? 'Bearer ' + token : '' },
        success: (res) => {
          if (token !== wx.getStorageSync('token')) {
            reject(sessionChangedError())
            return
          }
          if (res.statusCode === 401) {
            reject(sessionExpired('/assets'))
            return
          }
          let data
          try {
            data = JSON.parse(res.data)
          } catch (e) {
            reject({ message: '上传服务返回了无效数据' })
            return
          }

          const assetId = data && data.assetId
          const validAssetId = /^(?:[1-9][0-9]*)$/.test(String(assetId))
            && Number.isSafeInteger(Number(assetId))
          if (res.statusCode >= 200 && res.statusCode < 300 && data && data.success === true && validAssetId) {
            resolve({ assetId: String(assetId), url: resolveAssetUrl(String(assetId)) })
            return
          }
          if (res.statusCode >= 200 && res.statusCode < 300) {
            reject({ message: data && data.success === false
              ? getErrorMessage(data, '上传失败') : '上传服务返回的图片信息无效，请重试' })
            return
          }
          reject({ code: res.statusCode, message: getErrorMessage(data, '上传失败') })
        },
        fail: () => {
          reject(networkError())
        }
      })
    }
    afterLogin(send, reject)
  })
}

export function downloadPrivateAsset(assetId) {
  return new Promise((resolve, reject) => {
    if (!IS_API_CONFIGURED || !/^[0-9]+$/.test(String(assetId))) {
      reject({ message: '图片资源不可用' })
      return
    }
    const send = () => {
      const token = wx.getStorageSync('token')
      if (!token) {
        reject({ code: 'UNAUTHORIZED', message: '请先登录后重试' })
        return
      }
      wx.downloadFile({
        url: API_BASE_URL + '/assets/' + assetId + '/content',
        header: { Authorization: token ? 'Bearer ' + token : '' },
        success: res => {
          if (token !== wx.getStorageSync('token')) {
            reject(sessionChangedError())
            return
          }
          if (res.statusCode === 200) resolve(res.tempFilePath)
          else if (res.statusCode === 401) reject(sessionExpired('/assets/' + assetId + '/content'))
          else reject({ message: '无权查看或图片已失效' })
        },
        fail: () => reject({ message: '图片加载失败' })
      })
    }
    afterLogin(send, reject)
  })
}
