import assert from 'node:assert/strict'
import { test } from 'node:test'

let importId = 0

async function loadConfig(accountInfo) {
  globalThis.wx = { getAccountInfoSync: accountInfo }
  return import(`../utils/config.js?config-test=${++importId}`)
}

test('develop uses the local API only when WeChat reports a develop environment', async () => {
  const config = await loadConfig(() => ({ miniProgram: { envVersion: 'develop' } }))
  assert.equal(config.MINI_PROGRAM_ENV, 'develop')
  assert.equal(config.API_BASE_URL, 'http://localhost:8080/api')
  assert.equal(config.IS_API_CONFIGURED, true)
})

test('unknown environment fails closed instead of silently using localhost', async () => {
  const config = await loadConfig(() => { throw new Error('account info unavailable') })
  assert.equal(config.MINI_PROGRAM_ENV, 'unknown')
  assert.equal(config.API_BASE_URL, '')
  assert.equal(config.IS_API_CONFIGURED, false)
})

test('release without a HTTPS API origin cannot make requests', async () => {
  const config = await loadConfig(() => ({ miniProgram: { envVersion: 'release' } }))
  assert.equal(config.MINI_PROGRAM_ENV, 'release')
  assert.equal(config.IS_API_CONFIGURED, false)
})

test('mock login is available only for an explicit local develop configuration', async () => {
  const config = await loadConfig(() => ({ miniProgram: { envVersion: 'develop' } }))
  assert.equal(config.localDevMockCode({ devMockCode: 'mock_openid_demo' }, 'develop', 'http://localhost:8080/api'), 'mock_openid_demo')
  assert.equal(config.localDevMockCode({ devMockCode: 'mock_openid_demo' }, 'release', 'http://localhost:8080/api'), '')
  assert.equal(config.localDevMockCode({ devMockCode: 'mock_openid_demo' }, 'develop', 'https://api.example.test/api'), '')
  assert.equal(config.localDevMockCode({ devMockCode: 'not-mock' }, 'develop', 'http://localhost:8080/api'), '')
})

test('production API origins require a real HTTPS domain and exactly the API path', async () => {
  const { isProductionApiBaseUrl } = await loadConfig(() => ({ miniProgram: { envVersion: 'release' } }))
  const rejected = [
    'https://127.0.0.2/api', 'https://[::1]/api', 'https://api.localhost/api',
    'https://user:password@api.school.edu/api', 'https://api.school.edu/api?debug=true',
    'https://api.school.edu/api#fragment', 'https://api.school.edu/v1/api',
    'https://api.school.edu/api/', 'https://api.school.edu:/api',
    'https://api.school.edu:0/api', 'https://api.school.edu:65536/api',
    'https://api.school.edu:0000443/api', 'https://api.school.edu./api',
    'https://api..school.edu/api', 'https://api.school.123/api',
    'https://api.example.edu/api', 'https://example.com/api', 'https://api.example.org/api',
    'https://api.test/api', 'https://api.invalid/api', 'not-a-url'
  ]
  rejected.forEach(value => assert.equal(isProductionApiBaseUrl(value), false, value))
  ;['https://api.school.edu/api', 'https://api.school.edu:443/api',
    'https://api.school.edu:8443/api', 'https://API.SCHOOL.EDU/api']
    .forEach(value => assert.equal(isProductionApiBaseUrl(value), true, value))
})
