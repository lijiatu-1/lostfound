import assert from 'node:assert/strict'
import { readFileSync, existsSync } from 'node:fs'
import { test } from 'node:test'

const app = JSON.parse(readFileSync(new URL('../app.json', import.meta.url), 'utf8'))

test('every registered page has its script, layout, styles and event handlers', () => {
  for (const page of app.pages) {
    const base = new URL(`../${page}`, import.meta.url)
    const js = new URL(`${base.pathname}.js`, base)
    const wxml = new URL(`${base.pathname}.wxml`, base)
    const wxss = new URL(`${base.pathname}.wxss`, base)
    assert.ok(existsSync(js), `${page} has no JavaScript file`)
    assert.ok(existsSync(wxml), `${page} has no WXML file`)
    assert.ok(existsSync(wxss), `${page} has no WXSS file`)

    const script = readFileSync(js, 'utf8')
    const layout = readFileSync(wxml, 'utf8')
    assert.doesNotMatch(layout, /<[^>]*\bwx:(?:else|elif)\b[^>]*\bwx:for\b|<[^>]*\bwx:for\b[^>]*\bwx:(?:else|elif)\b/,
      `${page} cannot combine wx:for with wx:else or wx:elif on one node`)
    const events = [...layout.matchAll(/\b(?:bind|catch|capture-bind|capture-catch)[a-z-]+="([A-Za-z_$][\w$]*)"/g)]
    for (const [, handler] of events) {
      assert.match(script, new RegExp(`\\b${handler}\\s*\\(`),
        `${page} binds an undefined handler: ${handler}`)
    }
  }
})

test('page layouts keep their WXML tags balanced', () => {
  for (const page of app.pages) {
    const layout = readFileSync(new URL(`../${page}.wxml`, import.meta.url), 'utf8')
      .replace(/<!--[\s\S]*?-->/g, '')
    const stack = []
    const tags = /<\/?([A-Za-z][\w-]*)\b(?:[^>"']|"[^"]*"|'[^']*')*>/g
    for (const match of layout.matchAll(tags)) {
      const token = match[0]
      const name = match[1]
      if (token.startsWith('</')) {
        assert.equal(stack.pop(), name, `${page} has an unexpected closing ${name}`)
      } else if (!/\/\s*>$/.test(token)) {
        stack.push(name)
      }
    }
    assert.deepEqual(stack, [], `${page} has unclosed WXML tags`)
  }
})

test('page styles use classes instead of unsupported component tag selectors', () => {
  for (const page of app.pages) {
    const styles = readFileSync(new URL(`../${page}.wxss`, import.meta.url), 'utf8')
    assert.doesNotMatch(styles, /^\s*\.[^{}\n]+\s+(?:button|text|view|image|input|textarea)\s*\{/m,
      `${page} uses a component tag selector that WeChat may ignore`)
  }
})

test('publish keeps AI errors and completion feedback visible beyond the temporary toast', () => {
  const layout = readFileSync(new URL('../pages/publish/publish.wxml', import.meta.url), 'utf8')
  assert.match(layout, /wx:if="\{\{aiError\}\}"[^>]*class="ai-feedback ai-feedback-error"/)
  assert.match(layout, /\{\{aiError\}\}/)
  assert.match(layout, /\{\{aiNotice\}\}/)
  assert.match(layout, /重试仍可能消耗今日次数/)
})

test('application uses a multiline privacy-aware sheet instead of a system input dialog', () => {
  const layout = readFileSync(new URL('../pages/detail/detail.wxml', import.meta.url), 'utf8')
  const script = readFileSync(new URL('../pages/detail/detail.js', import.meta.url), 'utf8')
  assert.match(layout, /class="application-sheet-input"[^>]*maxlength="500"/)
  assert.match(layout, /仅发布者能查看这份申请/)
  assert.doesNotMatch(script, /editable:\s*true/)
  assert.match(layout, /!canInteract && applicationStatus/)
  assert.match(layout, /查看申请记录/)
})

test('detail does not show applicant actions before publisher identity is known', () => {
  const layout = readFileSync(new URL('../pages/detail/detail.wxml', import.meta.url), 'utf8')
  assert.match(layout, /authLoading && canInteract[\s\S]*正在核验身份/)
  assert.match(layout, /authError && canInteract[\s\S]*bindtap="refreshAuthStatus"/)
  assert.match(layout, /!authLoading && !authError && !isOwner && canInteract/)
  assert.match(layout, /!authLoading && !authError && !isOwner && !canInteract && applicationStatus/)
})

test('campus certification input limits match the backend database field limits', () => {
  const layout = readFileSync(new URL('../pages/auth/auth.wxml', import.meta.url), 'utf8')
  assert.match(layout, /maxlength="50"[^>]*data-field="studentId"/)
  assert.match(layout, /maxlength="100"[^>]*data-field="realName"/)
})

test('my applications identify the item before showing the applicant summary', () => {
  const layout = readFileSync(new URL('../pages/my-claim/my-claim.wxml', import.meta.url), 'utf8')
  assert.match(layout, /class="card-title">\{\{item\.itemTitle/)
  assert.match(layout, /class="card-summary">我的申请/)
  assert.match(layout, /class="empty-action" bindtap="goExplore"/)
})

test('active my-post cards expose editing before destructive actions', () => {
  const layout = readFileSync(new URL('../pages/my-publish/my-publish.wxml', import.meta.url), 'utf8')
  assert.match(layout, /item\.displayStatus === 'active'[^>]*catchtap="editItem"/)
  assert.match(layout, /item\.displayStatus === 'processing'[^>]*catchtap="goApplications"/)
  assert.match(layout, /item\.displayStatus === 'resolved'[^>]*catchtap="goToDetail"/)
  assert.ok(layout.indexOf('catchtap="editItem"') < layout.indexOf('catchtap="deleteItem"'))
})

test('received applications show the item and applicant before approval actions', () => {
  const layout = readFileSync(new URL('../pages/applications/applications.wxml', import.meta.url), 'utf8')
  assert.match(layout, /class="item-title">\{\{item\.itemTitle/)
  assert.match(layout, /class="applicant-name">申请人 · \{\{item\.applicantName/)
  assert.ok(layout.indexOf('class="item-title"') < layout.indexOf('class="actions"'))
})

test('publish submit action follows the form instead of covering inputs', () => {
  const layout = readFileSync(new URL('../pages/publish/publish.wxml', import.meta.url), 'utf8')
  const styles = readFileSync(new URL('../pages/publish/publish.wxss', import.meta.url), 'utf8')
  assert.ok(layout.indexOf('class="form-section"') < layout.indexOf('class="submit-btn'),
    'submit action should come after the form fields')
  const submitRule = styles.match(/\.submit-btn\s*\{([^}]*)\}/)?.[1]
  assert.ok(submitRule, 'publish submit button has no style rule')
  assert.doesNotMatch(submitRule, /position\s*:\s*(?:fixed|absolute)/,
    'submit action must not obscure the form on small screens')
  assert.match(layout, /data-field="title"[^>]*maxlength="100"|maxlength="100"[^>]*data-field="title"/)
  assert.match(layout, /data-field="location"[^>]*maxlength="255"|maxlength="255"[^>]*data-field="location"/)
  assert.match(layout, /<textarea class="form-textarea tags-textarea"[^>]*bindinput="onTagsInput"[^>]*maxlength="320"[^>]*auto-height/,
    'tag input must fit ten 30-character tags and separators')
  assert.match(layout, /class="field-count">\{\{formData\.description\.length\}\}\/500/)
  assert.match(layout, /class="form-error">\{\{formError\}\}/)
})

test('private chat makes open and closed states clear and keeps privacy guidance visible', () => {
  const list = readFileSync(new URL('../pages/conversations/conversations.wxml', import.meta.url), 'utf8')
  const listScript = readFileSync(new URL('../pages/conversations/conversations.js', import.meta.url), 'utf8')
  const chat = readFileSync(new URL('../pages/chat/chat.wxml', import.meta.url), 'utf8')
  assert.match(list, /status-chip/)
  assert.match(list, /unread-badge/)
  assert.match(list, /item\.unreadCount > 0/)
  assert.match(list, /bindtap="goDiscover"/)
  assert.match(listScript, /goDiscover\(\)\s*\{\s*wx\.switchTab\(\{ url: '\/pages\/index\/index' \}\)/)
  assert.match(list, /无法继续发送/)
  assert.match(chat, /会话已结束，历史消息仍可查看/)
  assert.match(chat, /仅双方可见 · 请勿发送电话、证件号或精确位置/)
})

test('message center exposes private chat alongside system notifications', () => {
  const profile = readFileSync(new URL('../pages/mine/mine.wxml', import.meta.url), 'utf8')
  const messages = readFileSync(new URL('../pages/messages/messages.wxml', import.meta.url), 'utf8')
  assert.match(profile, /私信会话[\s\S]*conversationUnreadCount > 0/)
  assert.match(profile, /系统通知[\s\S]*notificationUnreadCount > 0/)
  assert.match(messages, /class="chat-entry" bindtap="goChats"/)
  assert.match(messages, /conversationUnreadCount > 0/)
})

test('profile error state keeps a local re-login recovery action reachable', () => {
  const layout = readFileSync(new URL('../pages/mine/mine.wxml', import.meta.url), 'utf8')
  const styles = readFileSync(new URL('../pages/mine/mine.wxss', import.meta.url), 'utf8')
  const start = layout.indexOf('<view wx:elif="{{error}}"')
  const end = layout.indexOf('<block wx:else>', start)
  assert.ok(start >= 0 && end > start)
  const errorState = layout.slice(start, end)
  assert.match(errorState, /bindtap="retry"/)
  assert.match(errorState, /bindtap="clearCache"/)
  assert.match(styles, /\.state-recovery\s*\{[^}]*min-height:\s*80rpx/)
})

test('nickname editing uses the in-page campus sheet instead of a system prompt', () => {
  const layout = readFileSync(new URL('../pages/mine/mine.wxml', import.meta.url), 'utf8')
  const script = readFileSync(new URL('../pages/mine/mine.js', import.meta.url), 'utf8')
  assert.match(layout, /class="profile-sheet"/)
  assert.match(layout, /disabled="\{\{profileSaving\}\}"/)
  assert.doesNotMatch(script.slice(script.indexOf('editProfile()'), script.indexOf('clearCache()')), /showModal/)
})
