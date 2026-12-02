import assert from 'node:assert/strict'
import { test } from 'node:test'
import { auditDependencies, parseDependencyTree, requireKnownJacksonFixes } from '../scripts/audit-maven-dependencies.mjs'

const TREE = `local.private:project:jar:1.0.0
+- org.example:library:jar:2.0:compile
|  \\- org.example:transitive:jar:linux-x86_64:3.1:runtime
\\- org.example:library:jar:2.0:test
`
const DEPS = parseDependencyTree(TREE)
const ok = results => ({ ok: true, json: async () => ({ results }) })

test('official Jackson affected ranges are blocked even when OSV has no finding', async () => {
  for (const [group, versions] of [
    ['com.fasterxml.jackson.core', ['2.0.0', '2.18.10', '2.19.0', '2.21.5', '2.21.6', '2.22.2']],
    ['tools.jackson.core', ['3.0.0', '3.1.5', '3.1.6', '3.2.2']]
  ]) for (const version of versions) {
    const dependency = { name: `${group}:jackson-databind`, version, scopes: ['runtime'] }
    await assert.rejects(auditDependencies([dependency], {
      fetcher: async () => assert.fail('must reject the official affected range before querying OSV')
    }), /GHSA-wv8q-qhhj-9h54/)
  }
})

test('Jackson fixed range boundaries pass the local advisory gate and still query OSV', async () => {
  for (const [group, versions] of [
    ['com.fasterxml.jackson.core', ['2.18.11', '2.21.7', '2.22.3']],
    ['tools.jackson.core', ['3.1.7', '3.2.3']]
  ]) for (const version of versions) {
    const dependency = { name: `${group}:jackson-databind`, version, scopes: ['compile'] }
    let queried = false
    const report = await auditDependencies([dependency], { fetcher: async () => {
      queried = true
      return ok([{}])
    } })
    assert.equal(queried, true)
    assert.deepEqual(report.findings, [])
  }
})

test('unclassified Jackson version qualifiers require review instead of bypassing the advisory gate', () => {
  for (const version of ['3.1.7-SNAPSHOT', '3.1.7-rc1', '2.21', '3.1.7.1']) {
    assert.throws(() => requireKnownJacksonFixes([
      { name: 'tools.jackson.core:jackson-databind', version }
    ]), /版本需人工复核/)
  }
  assert.doesNotThrow(() => requireKnownJacksonFixes(DEPS))
})

test('dependency tree parser excludes the local project and deduplicates package versions', () => {
  assert.deepEqual(DEPS, [
    { name: 'org.example:library', version: '2.0', scopes: ['compile', 'test'] },
    { name: 'org.example:transitive', version: '3.1', scopes: ['runtime'] }
  ])
})

test('empty, incomplete and malformed dependency trees do not pass the scanner', () => {
  for (const tree of ['', 'local:project:jar:1', '+- org.example:a:jar:1:compile',
    'local:project:jar:1\n+- bad coordinate',
    'local:project:jar:1\n+- org.example:a:jar:1:system',
    'local:project:jar:1\n+- org.example:a:zip:1:runtime']) {
    assert.throws(() => parseDependencyTree(tree))
  }
})

test('OSV scan sends only Maven coordinates to the fixed HTTPS endpoint', async () => {
  const report = await auditDependencies(DEPS, { fetcher: async (url, options) => {
    assert.equal(url, 'https://api.osv.dev/v1/querybatch')
    assert.equal(options.method, 'POST')
    assert.equal(options.redirect, 'error')
    assert.ok(options.signal instanceof AbortSignal)
    const payload = JSON.parse(options.body)
    assert.deepEqual(payload.queries, DEPS.map(dep => ({
      package: { ecosystem: 'Maven', name: dep.name }, version: dep.version
    })))
    assert.doesNotMatch(options.body, /local.private|project|scopes/)
    return ok([{}, {}])
  } })
  assert.equal(report.packages, 2)
  assert.deepEqual(report.findings, [])
})

test('OSV scan follows per-query pages without losing or duplicating findings', async () => {
  let calls = 0
  const report = await auditDependencies(DEPS, { fetcher: async (_url, options) => {
    const queries = JSON.parse(options.body).queries
    if (++calls === 1) return ok([
      { vulns: [{ id: 'GHSA-one' }], next_page_token: 'second-page' },
      { vulns: [{ id: 'GHSA-two' }] }
    ])
    assert.equal(queries.length, 1)
    assert.equal(queries[0].package.name, DEPS[0].name)
    assert.equal(queries[0].page_token, 'second-page')
    return ok([{ vulns: [{ id: 'GHSA-one' }, { id: 'GHSA-three' }] }])
  } })
  assert.equal(calls, 2)
  assert.deepEqual(report.findings.map(finding => finding.id), ['GHSA-one', 'GHSA-two', 'GHSA-three'])
  assert.equal(report.findings[1].scopes[0], 'runtime')
})

test('OSV batches large dependency trees and checks every result', async () => {
  const dependencies = Array.from({ length: 205 }, (_, n) => ({
    name: `org.example:library-${n}`, version: '1', scopes: ['test']
  }))
  const sizes = []
  const report = await auditDependencies(dependencies, { fetcher: async (_url, options) => {
    const queries = JSON.parse(options.body).queries
    sizes.push(queries.length)
    return ok(queries.map(() => ({})))
  } })
  assert.deepEqual(sizes, [100, 100, 5])
  assert.equal(report.packages, 205)
})

test('network errors and incomplete or invalid OSV responses fail closed', async () => {
  const responses = [
    async () => { throw new Error('network secret must not appear') },
    async () => ({ ok: false }),
    async () => ({ ok: true, json: async () => { throw new Error('invalid json') } }),
    async () => ({ ok: true, json: async () => ({ results: [] }) }),
    async () => ok([null, {}]),
    async () => ok([{ error: { message: 'lookup unavailable' } }, {}]),
    async () => ok([{ warning: 'partial result' }, {}]),
    async () => ok([{ vulns: 'invalid' }, {}]),
    async () => ok([{ vulns: [{}] }, {}]),
    async () => ok([{ next_page_token: '' }, {}])
  ]
  for (const fetcher of responses) {
    await assert.rejects(auditDependencies(DEPS, { fetcher }), error => {
      assert.doesNotMatch(error.message, /secret/)
      return true
    })
  }
})

test('OSV cannot silently pass an empty scan or infinite pagination', async () => {
  await assert.rejects(auditDependencies([], { fetcher: async () => assert.fail('must not query') }))
  let calls = 0
  await assert.rejects(auditDependencies(DEPS, { fetcher: async () => {
    calls++
    return ok([{ next_page_token: 'repeat' }, { next_page_token: 'repeat' }])
  } }), /分页超出限制/)
  assert.equal(calls, 10)
})
