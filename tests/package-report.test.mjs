import assert from 'node:assert/strict'
import { test } from 'node:test'
import { auditPackageReport } from '../scripts/audit-mini-program-package.mjs'

const expected = new Map([['app.js', 12], ['utils/runtime-config.local.js', 8]])
const report = () => ({ files: [...expected].map(([path, size]) => ({ path, size })), statis: { allSize: 20 } })

test('actual package report requires exactly the current runtime files and sizes', () => {
  assert.deepEqual(auditPackageReport(report(), expected), { files: 2, bytes: 20 })
  assert.throws(() => auditPackageReport({}, expected), /缺少实际/)
  assert.throws(() => auditPackageReport({ files: [] }, expected), /缺少实际/)
})

test('actual package report rejects private, development and noncanonical paths', () => {
  for (const path of ['.env.local', 'backend/application.yml', 'uploads/card.jpg',
    'project.private.config.json', 'tests/test.js', 'utils/runtime-config.example.js',
    '../app.js', '/app.js', 'utils\\runtime-config.local.js']) {
    const input = report()
    input.files.push({ path, size: 1 })
    assert.throws(() => auditPackageReport(input, expected), /未知或非运行/)
  }
})

test('actual package report cannot omit runtime configuration or duplicate another file', () => {
  const missing = report()
  missing.files.pop()
  assert.throws(() => auditPackageReport(missing, expected), /缺少当前运行/)
  const duplicate = report()
  duplicate.files.push(duplicate.files[0])
  assert.throws(() => auditPackageReport(duplicate, expected), /重复文件/)
})

test('actual package report rejects changed sources and invalid sizes', () => {
  for (const size of [11, -1, 12.5, '12', Number.MAX_SAFE_INTEGER + 1]) {
    const input = report()
    input.files[0].size = size
    assert.throws(() => auditPackageReport(input, expected), /大小不一致/)
  }
})

test('actual package report rejects inconsistent or absent aggregate size', () => {
  for (const allSize of [undefined, 19, '20', -20]) {
    const input = report()
    input.statis.allSize = allSize
    assert.throws(() => auditPackageReport(input, expected), /总体积/)
  }
})
