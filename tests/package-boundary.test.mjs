import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'
import { test } from 'node:test'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

const project = JSON.parse(readFileSync(new URL('../project.config.json', import.meta.url), 'utf8'))
const projectRoot = fileURLToPath(new URL('../', import.meta.url))

// The installed WeChat builder matches suffixes literally, not as wildcard globs.
function excluded(path) {
  const normalized = path.replace(/\\/g, '/').replace(/^\//, '').toLowerCase()
  const filename = normalized.split('/').at(-1)
  return project.packOptions.ignore.some(({ type, value }) => {
    const pattern = value.toLowerCase().replace(/^\//, '')
    if (type === 'file') return normalized === pattern
    if (type === 'folder') return normalized.startsWith(`${pattern}/`)
    if (type === 'prefix') return filename.startsWith(pattern)
    if (type === 'suffix') return filename.endsWith(pattern)
    assert.fail(`Unsupported packaging rule: ${type}`)
  })
}

test('mini-program package excludes local credentials, private settings and development files', () => {
  const gitignore = readFileSync(new URL('../.gitignore', import.meta.url), 'utf8')
  assert.match(gitignore, /^\.env$/m)
  assert.match(gitignore, /^\.env\.\*$/m)
  // An include overrides an ignore in WeChat's builder; keep this boundary closed.
  assert.deepEqual(project.packOptions.include, [])
  for (const path of [
    '.env', '.env.local', '.env.production', '.env.local.bak', 'utils/.env.local',
    'project.private.config.json', 'pages/index/index-simple.js',
    'utils/runtime-config.example.js', '.git/config', '.github/workflows/backend-ci.yml',
    '.idea/workspace.xml', '.vscode/settings.json', '.claude/settings.local.json',
    '.codemap/cache.json', '.codemap.json', '.codemapignore', '.gitignore',
    'backend/src/main/resources/application.yml', 'uploads/private/student-card.jpg',
    'scripts/generate_tab_icons.py', 'tests/config.test.mjs', 'README.md',
    '部署方案.md', 'test_login.ps1', 'create_icons.py', 'debug.log',
    'tls/private.key', 'tls/certificate.pem', 'database-backup.sql',
    'BACKEND\\src\\main\\resources\\application.yml'
  ]) assert.equal(excluded(path), true, `${path} must not enter the mini-program package`)
  for (const { type, value } of project.packOptions.ignore) {
    if (type === 'suffix' || type === 'prefix') assert.doesNotMatch(value, /[?*]/)
  }
})

test('packaging boundary preserves all runtime pages, images and injected API configuration', () => {
  const app = JSON.parse(readFileSync(new URL('../app.json', import.meta.url), 'utf8'))
  const required = [
    'app.js', 'app.json', 'app.wxss', 'sitemap.json', 'utils/api.js', 'utils/config.js',
    'utils/runtime-config.local.js', 'utils/formatTime.js', 'utils/publishNavigation.js',
    ...app.pages.flatMap(page => ['js', 'json', 'wxml', 'wxss'].map(ext => `${page}.${ext}`)),
    ...app.tabBar.list.flatMap(tab => [tab.iconPath, tab.selectedIconPath])
  ]
  required.forEach(path => assert.equal(excluded(path), false, `${path} is required at runtime`))
})

test('all files admitted by the packaging rules are known mini-program runtime files', () => {
  const app = JSON.parse(readFileSync(new URL('../app.json', import.meta.url), 'utf8'))
  const expected = new Set([
    'app.js', 'app.json', 'app.wxss', 'sitemap.json', 'project.config.json',
    'utils/api.js', 'utils/config.js', 'utils/formatTime.js',
    'utils/publishNavigation.js', 'utils/runtime-config.local.js',
    ...app.pages.flatMap(page => ['js', 'json', 'wxml', 'wxss'].map(ext => `${page}.${ext}`)),
    ...app.tabBar.list.flatMap(tab => [tab.iconPath, tab.selectedIconPath])
  ])
  const included = []
  function walk(relative = '') {
    for (const entry of readdirSync(join(projectRoot, relative), { withFileTypes: true })) {
      const path = relative ? `${relative}/${entry.name}` : entry.name
      if (entry.isDirectory()) {
        if (!excluded(`${path}/__package_probe__`)) walk(path)
      } else if (!excluded(path)) {
        assert.equal(entry.isFile(), true, `${path} is not a regular runtime file`)
        included.push(path)
      }
    }
  }
  walk()
  assert.deepEqual(included.filter(path => !expected.has(path)).sort(), [])
})
