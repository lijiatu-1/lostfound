import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

function rule(page, selector) {
  const css = readFileSync(new URL(`../pages/${page}/${page}.wxss`, import.meta.url), 'utf8')
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const match = css.match(new RegExp(`${escaped}\\s*\\{([^}]*)\\}`))
  assert.ok(match, `Missing ${selector} in ${page}`)
  return match[1]
}

function rpx(style, property) {
  const match = style.match(new RegExp(`${property}:\\s*(\\d+(?:\\.\\d+)?)rpx`))
  assert.ok(match, `Missing ${property}`)
  return Number(match[1])
}

test('critical item metadata and post actions remain readable and tappable', () => {
  assert.ok(rpx(rule('index', '.item-time'), 'font-size') >= 24)
  assert.ok(rpx(rule('index', '.item-location'), 'font-size') >= 24)
  assert.ok(rpx(rule('detail', '.detail-time'), 'font-size') >= 24)
  assert.ok(rpx(rule('my-publish', '.action-item'), 'font-size') >= 24)
  assert.ok(rpx(rule('my-publish', '.action-item'), 'min-height') >= 88)
  assert.ok(rpx(rule('publish', '.image-delete'), 'width') >= 88)
  assert.ok(rpx(rule('publish', '.image-delete'), 'height') >= 88)
  assert.ok(rpx(rule('detail', '.action-btn'), 'height') >= 88)
  assert.ok(rpx(rule('detail', '.application-sheet-close'), 'width') >= 88)
  assert.ok(rpx(rule('messages', '.msg-mark-all'), 'min-height') >= 88)
  assert.ok(rpx(rule('messages', '.msg-time'), 'font-size') >= 24)
  assert.ok(rpx(rule('chat', '.send-btn'), 'height') >= 88)
  assert.ok(rpx(rule('chat', '.time'), 'font-size') >= 24)
  assert.ok(rpx(rule('my-claim', '.chat-link'), 'height') >= 88)
})

test('secondary controls meet the 88rpx touch target', () => {
  assert.ok(rpx(rule('index', '.empty-btn'), 'min-height') >= 88)
  assert.ok(rpx(rule('applications', '.item-state-retry'), 'min-height') >= 88)
  assert.ok(rpx(rule('applications', '.renew-link'), 'min-height') >= 88)
  assert.ok(rpx(rule('mine', '.profile-sheet-close'), 'width') >= 88)
  assert.ok(rpx(rule('mine', '.profile-sheet-close'), 'height') >= 88)
  assert.ok(rpx(rule('detail', '.detail-review-link'), 'min-height') >= 88)
  assert.ok(rpx(rule('auth', '.state-retry'), 'min-height') >= 88)
})

test('discovery search has a visible submit action in addition to keyboard confirm', () => {
  const wxml = readFileSync(new URL('../pages/index/index.wxml', import.meta.url), 'utf8')
  assert.match(wxml, /<view class="search-icon" aria-hidden="true"><\/view>/)
  assert.match(wxml, /class="search-submit" bindtap="onSearchConfirm"/)
  assert.ok(rpx(rule('index', '.search-input-wrap'), 'height') >= 88)
  assert.ok(rpx(rule('index', '.search-submit'), 'min-width') >= 88)
  assert.equal(rpx(rule('index', '.search-input'), 'height'), 88)
  assert.match(rule('index', '.search-input'), /padding:\s*0;/)
  assert.match(rule('index', '.search-input-wrap'), /align-items:\s*center/)
  assert.doesNotMatch(rule('index', '.search-icon'), /transform:|top:/)
})

test('the entire magnifier drawing is centered, including its diagonal handle', () => {
  const box = rule('index', '.search-icon')
  const ring = rule('index', '.search-icon::before')
  const handle = rule('index', '.search-icon::after')
  assert.match(box, /align-self:\s*center/)
  assert.match(ring, /box-sizing:\s*border-box/)
  assert.match(handle, /transform:\s*rotate\(45deg\)/)
  assert.match(handle, /transform-origin:\s*left center/)
  const diagonal = Math.SQRT1_2
  const halfStroke = rpx(handle, 'height') / 2
  const startX = rpx(handle, 'left')
  const startY = rpx(handle, 'top') + halfStroke
  const endX = startX + (rpx(handle, 'width') + halfStroke) * diagonal
  const endY = startY + (rpx(handle, 'width') + halfStroke) * diagonal
  const minX = Math.min(rpx(ring, 'left'), startX - halfStroke * diagonal)
  const minY = Math.min(rpx(ring, 'top'), startY - halfStroke * diagonal)
  const maxX = Math.max(rpx(ring, 'left') + rpx(ring, 'width'), endX)
  const maxY = Math.max(rpx(ring, 'top') + rpx(ring, 'height'), endY)
  assert.ok(Math.abs((minX + maxX) / 2 - rpx(box, 'width') / 2) < 0.25)
  assert.ok(Math.abs((minY + maxY) / 2 - rpx(box, 'height') / 2) < 0.25)
})

test('chat bubbles wrap long unbroken text inside the message lane', () => {
  const bubble = rule('chat', '.bubble')
  assert.match(bubble, /max-width:\s*100%/)
  assert.match(bubble, /word-break:\s*break-all/)
})

test('single-line publish inputs have no vertical padding that offsets the native caret', () => {
  const input = rule('publish', '.form-input')
  assert.match(input, /padding:\s*0\s+18rpx/)
  assert.doesNotMatch(input, /line-height:/)
})

test('my-post thumbnails fill the card height without taking space from its actions', () => {
  assert.match(rule('my-publish', '.publish-card'), /position:\s*relative/)
  const thumbnail = rule('my-publish', '.card-image, .card-image-placeholder')
  assert.match(thumbnail, /position:\s*absolute/)
  assert.match(thumbnail, /height:\s*100%/)
  assert.equal(rpx(thumbnail, 'width'), rpx(rule('my-publish', '.card-content'), 'margin-left'))
})

test('publish photo guidance is readable on narrow screens', () => {
  assert.ok(rpx(rule('publish', '.upload-hint'), 'font-size') >= 26)
  assert.ok(rpx(rule('publish', '.section-number'), 'font-size') >= 24)
})
