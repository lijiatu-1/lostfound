import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { matchesGlob } from 'node:path'
import { test } from 'node:test'

const project = JSON.parse(readFileSync(new URL('../project.config.json', import.meta.url), 'utf8'))
const app = JSON.parse(readFileSync(new URL('../app.json', import.meta.url), 'utf8'))
const ignores = project.watchOptions?.ignore || []
const ignored = path => ignores.some(pattern => matchesGlob(path, pattern))

test('watch configuration excludes backend uploads and tooling changes', () => {
  assert.ok(ignores.length > 0)
  assert.ok(ignores.every(pattern => typeof pattern === 'string'))
  for (const path of [
    'backend/target/watcher-probe.js', 'backend/target/dev-media/item/photo.jpg',
    'backend/target/surefire-reports/report.xml', 'backend/src/main/resources/application.yml',
    'uploads/media/item/photo.png', 'uploads/media/certification/card.jpg',
    'tests/page-loading.test.mjs', 'scripts/audit-mini-program-package.mjs',
    '.idea/workspace.xml', '.git/index', '.github/workflows/backend-ci.yml',
    '.env.local', 'README.md', 'backend/README.md', 'test_api.ps1'
  ]) assert.equal(ignored(path), true, `${path} must not reset a running mini-program draft`)
})

test('file-watch exclusions retain every frontend page asset and configuration', () => {
  for (const path of [
    'app.js', 'app.json', 'app.wxss', 'project.config.json', 'project.private.config.json',
    'sitemap.json', 'utils/api.js', 'utils/config.js', 'utils/runtime-config.local.js',
    'utils/formatTime.js', 'utils/publishNavigation.js',
    ...app.pages.flatMap(page => ['js', 'wxml', 'wxss', 'json'].map(extension => `${page}.${extension}`)),
    ...app.tabBar.list.flatMap(tab => [tab.iconPath, tab.selectedIconPath])
  ]) assert.equal(ignored(path), false, `${path} changes must remain visible to the developer tool`)
})
