/**
 * 格式化时间为"xx分钟前"等友好格式
 * 从7个页面中提取的共享工具函数
 */
function formatTimeAgo(dateStr) {
  if (!dateStr) return ''
  // Older API rows may use a space instead of "T"; normalize it for iOS WebView.
  const normalized = typeof dateStr === 'string'
    ? dateStr.trim().replace(/^(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2}(?::\d{2})?)/, '$1T$2')
    : dateStr
  const past = new Date(normalized)
  const timestamp = past.getTime()
  if (!Number.isFinite(timestamp)) return ''
  const diff = Date.now() - timestamp

  const minute = 60 * 1000
  const hour = 60 * minute
  const day = 24 * hour

  // A slightly fast device clock is harmless; a date far in the future is not "just now".
  if (diff < -minute) return formatCalendarDate(past)
  if (diff < minute) return '刚刚'
  if (diff < hour) return Math.floor(diff / minute) + '分钟前'
  if (diff < day) return Math.floor(diff / hour) + '小时前'
  if (diff < 30 * day) return Math.floor(diff / day) + '天前'
  return formatCalendarDate(past)
}

function formatCalendarDate(date) {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

/**
 * 获取申请状态文字
 */
function getStatusText(status) {
  const statusMap = {
    pending: '待处理',
    accepted: '已通过',
    rejected: '已拒绝',
    closed: '已关闭'
  }
  return statusMap[status] || status
}

module.exports = {
  formatTimeAgo,
  getStatusText
}
