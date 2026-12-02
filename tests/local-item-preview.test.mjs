import assert from 'node:assert/strict'
import { test } from 'node:test'

globalThis.wx = { getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop' } }) }
const { cacheLocalItemPreview, resolveAssetUrl } = await import('../utils/api.js')

function setup() {
  const requests = []
  const writes = []
  globalThis.wx = {
    env: { USER_DATA_PATH: 'wxfile://usr' },
    getFileSystemManager: () => ({ writeFile: options => writes.push(options) }),
    request: options => requests.push(options)
  }
  return { requests, writes }
}

test('local public item image retries through a bounded binary request and one local file', async () => {
  const { requests, writes } = setup()
  const url = resolveAssetUrl('99101')
  const first = cacheLocalItemPreview(url)
  const second = cacheLocalItemPreview(url)
  assert.equal(requests.length, 1)
  assert.equal(requests[0].responseType, 'arraybuffer')
  assert.equal(requests[0].header, undefined)

  const bytes = new Uint8Array([0xff, 0xd8, 0xff]).buffer
  requests[0].success({ statusCode: 200, header: { 'Content-Type': 'image/jpeg' }, data: bytes })
  assert.equal(writes.length, 1)
  assert.equal(writes[0].filePath, 'wxfile://usr/lostp-item-preview-99101.jpg')
  assert.equal(writes[0].data, bytes)
  writes[0].success()
  assert.equal(await first, writes[0].filePath)
  assert.equal(await second, writes[0].filePath)
})

test('preview fallback refuses remote, arbitrary and non-image responses', async () => {
  const { requests, writes } = setup()
  await assert.rejects(cacheLocalItemPreview('https://evil.example/api/assets/1/content'))
  await assert.rejects(cacheLocalItemPreview('http://localhost:8080/api/assets/1/content?extra=1'))
  assert.equal(requests.length, 0)

  const url = resolveAssetUrl('99102')
  const first = cacheLocalItemPreview(url)
  requests[0].success({ statusCode: 200, header: { 'content-type': 'text/html' }, data: new Uint8Array([1]).buffer })
  await assert.rejects(first)
  assert.equal(writes.length, 0)

  const retry = cacheLocalItemPreview(url)
  assert.equal(requests.length, 2)
  requests[1].fail({ errMsg: 'offline' })
  await assert.rejects(retry)
})
