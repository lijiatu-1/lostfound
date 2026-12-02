import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { test } from 'node:test'

const require = createRequire(import.meta.url)
const { formatTimeAgo } = require('../utils/formatTime.js')

test('invalid times do not leak Invalid Date into item or message cards', () => {
  assert.equal(formatTimeAgo('not a date'), '')
  assert.equal(formatTimeAgo(''), '')
})

test('legacy space-separated timestamps are accepted', () => {
  const recent = new Date(Date.now() - 5 * 60 * 1000)
  const legacy = `${recent.getFullYear()}-${String(recent.getMonth() + 1).padStart(2, '0')}-${String(recent.getDate()).padStart(2, '0')} ${String(recent.getHours()).padStart(2, '0')}:${String(recent.getMinutes()).padStart(2, '0')}:${String(recent.getSeconds()).padStart(2, '0')}`
  assert.match(formatTimeAgo(legacy), /^(?:4|5)分钟前$/)
})

test('future timestamps use a stable calendar date rather than just now', () => {
  const future = new Date(Date.now() + 24 * 60 * 60 * 1000)
  const expected = `${future.getFullYear()}-${String(future.getMonth() + 1).padStart(2, '0')}-${String(future.getDate()).padStart(2, '0')}`
  assert.equal(formatTimeAgo(future.toISOString()), expected)
})
