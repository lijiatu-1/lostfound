// Deployment-specific API origins are supplied in runtime-config.local.js.
let runtimeConfig = {}
try {
  runtimeConfig = require('./runtime-config.local.js') || {}
} catch (e) {}

function getEnvironment() {
  try {
    const info = wx.getAccountInfoSync && wx.getAccountInfoSync()
    const version = info && info.miniProgram && info.miniProgram.envVersion
    return ['develop', 'trial', 'release'].includes(version) ? version : 'unknown'
  } catch (e) {
    return 'unknown'
  }
}

export const MINI_PROGRAM_ENV = getEnvironment()
const urls = runtimeConfig.apiBaseUrls || runtimeConfig.API_BASE_URLS || {}
const configured = runtimeConfig.API_BASE_URL || urls[MINI_PROGRAM_ENV]
export const API_BASE_URL = (configured || (MINI_PROGRAM_ENV === 'develop' ? 'http://localhost:8080/api' : '')).replace(/\/+$/, '')
// An unrecognized runtime is never trusted with development-only HTTP URLs.
const productionLike = MINI_PROGRAM_ENV !== 'develop'
export function isProductionApiBaseUrl(value) {
  if (typeof value !== 'string') return false
  const match = /^https:\/\/([a-z0-9.-]+)(?::([0-9]{1,5}))?\/api$/i.exec(value)
  if (!match) return false
  const host = match[1].toLowerCase()
  const labels = host.split('.')
  if (host.length > 253 || labels.length < 2 ||
    labels.some(label => !/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/i.test(label)) ||
    !/[a-z]/i.test(labels[labels.length - 1])) return false
  if (match[2] && (Number(match[2]) < 1 || Number(match[2]) > 65535)) return false
  return !['localhost', 'example', 'test', 'invalid', 'example.edu', 'example.com', 'example.net', 'example.org']
    .some(reserved => host === reserved || host.endsWith('.' + reserved))
}

export const IS_API_CONFIGURED = Boolean(API_BASE_URL) &&
  (!productionLike || isProductionApiBaseUrl(API_BASE_URL))

// Local simulator accounts are opt-in and must never be sent to a remote API.
export function localDevMockCode(config, environment, apiBaseUrl) {
  const code = config && config.devMockCode
  return environment === 'develop' &&
    /^http:\/\/(localhost|127\.0\.0\.1):\d+\/api$/.test(apiBaseUrl) &&
    typeof code === 'string' && /^mock_[A-Za-z0-9_]{1,64}$/.test(code)
    ? code : ''
}

export const DEV_MOCK_CODE = localDevMockCode(runtimeConfig, MINI_PROGRAM_ENV, API_BASE_URL)
