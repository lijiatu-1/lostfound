import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { inflateSync } from 'node:zlib'

const root = path.resolve(import.meta.dirname, '..')

function visiblePixelCount(png) {
  assert.equal(png.subarray(0, 8).toString('hex'), '89504e470d0a1a0a')
  let offset = 8
  let width = 0
  let height = 0
  const compressed = []
  while (offset < png.length) {
    const length = png.readUInt32BE(offset)
    const type = png.toString('ascii', offset + 4, offset + 8)
    const data = png.subarray(offset + 8, offset + 8 + length)
    if (type === 'IHDR') {
      width = data.readUInt32BE(0)
      height = data.readUInt32BE(4)
      assert.equal(data[8], 8, 'icons need 8-bit channels')
      assert.equal(data[9], 6, 'icons need RGBA channels')
    }
    if (type === 'IDAT') compressed.push(data)
    offset += length + 12
    if (type === 'IEND') break
  }
  assert.ok(width >= 72 && height >= 72, 'icons need retina resolution')
  const scanlines = inflateSync(Buffer.concat(compressed))
  const rowSize = width * 4
  let previous = Buffer.alloc(rowSize)
  let position = 0
  let visible = 0
  for (let y = 0; y < height; y++) {
    const filter = scanlines[position++]
    const row = Buffer.from(scanlines.subarray(position, position + rowSize))
    position += rowSize
    for (let x = 0; x < rowSize; x++) {
      const left = x >= 4 ? row[x - 4] : 0
      const above = previous[x]
      const upperLeft = x >= 4 ? previous[x - 4] : 0
      let predictor = 0
      if (filter === 1) predictor = left
      else if (filter === 2) predictor = above
      else if (filter === 3) predictor = Math.floor((left + above) / 2)
      else if (filter === 4) {
        const p = left + above - upperLeft
        const distances = [Math.abs(p - left), Math.abs(p - above), Math.abs(p - upperLeft)]
        predictor = distances.indexOf(Math.min(...distances)) === 0 ? left
          : distances.indexOf(Math.min(...distances)) === 1 ? above : upperLeft
      } else assert.equal(filter, 0, 'unsupported PNG row filter')
      row[x] = (row[x] + predictor) & 255
    }
    for (let x = 3; x < rowSize; x += 4) if (row[x] > 0) visible++
    previous = row
  }
  return visible
}

test('all tab bar images contain visible artwork and selected variants', () => {
  const tabs = JSON.parse(fs.readFileSync(path.join(root, 'app.json'), 'utf8')).tabBar.list
  for (const tab of tabs) {
    const regular = fs.readFileSync(path.join(root, tab.iconPath))
    const selected = fs.readFileSync(path.join(root, tab.selectedIconPath))
    assert.ok(visiblePixelCount(regular) > 800, `${tab.text} icon is blank`)
    assert.ok(visiblePixelCount(selected) > 800, `${tab.text} selected icon is blank`)
    assert.notDeepEqual(regular, selected, `${tab.text} needs a selected variant`)
  }
})
