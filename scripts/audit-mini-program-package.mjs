import { readFileSync, lstatSync, existsSync } from 'node:fs'
import { resolve, join } from 'node:path'
import { fileURLToPath } from 'node:url'

// Input is the developer tool's exported code-dependency report, not a list
// synthesized from packOptions. This checks its boundary against current files;
// it does not prove uploaded bytes, HTTPS configuration or third-party behavior.
export function auditPackageReport(report, expectedFiles) {
  if (!report || !Array.isArray(report.files) || report.files.length === 0
      || !(expectedFiles instanceof Map) || expectedFiles.size === 0) {
    throw new Error('缺少实际代码包文件清单或当前运行文件')
  }
  const seen = new Set()
  let bytes = 0
  for (const entry of report.files) {
    const path = entry?.path
    if (typeof path !== 'string' || !expectedFiles.has(path)) {
      throw new Error('代码包包含未知或非运行文件，不予放行')
    }
    if (seen.has(path)) throw new Error('代码包清单存在重复文件')
    seen.add(path)
    if (!Number.isSafeInteger(entry.size) || entry.size < 0
        || entry.size !== expectedFiles.get(path)) {
      throw new Error(`代码包分析与当前文件大小不一致：${path}；请重新编译并导出`)
    }
    bytes += entry.size
  }
  if (seen.size !== expectedFiles.size) throw new Error('代码包缺少当前运行文件')
  if (!Number.isSafeInteger(bytes) || report.statis?.allSize !== bytes) {
    throw new Error('代码包总体积与文件清单不一致')
  }
  return { files: seen.size, bytes }
}

function currentRuntimeFiles(root) {
  const app = JSON.parse(readFileSync(join(root, 'app.json'), 'utf8'))
  const required = [
    'app.js', 'app.json', 'app.wxss', 'sitemap.json', 'project.config.json',
    'utils/api.js', 'utils/config.js', 'utils/formatTime.js',
    'utils/publishNavigation.js', 'utils/runtime-config.local.js',
    ...app.pages.flatMap(page => ['js', 'wxml', 'wxss'].map(ext => `${page}.${ext}`)),
    ...app.tabBar.list.flatMap(tab => [tab.iconPath, tab.selectedIconPath])
  ]
  const optional = app.pages.map(page => `${page}.json`).filter(path => existsSync(join(root, path)))
  const files = new Map()
  for (const path of [...required, ...optional]) {
    if (typeof path !== 'string' || !/^[A-Za-z0-9_-]+(?:\/[A-Za-z0-9_-]+)*(?:\.[a-z0-9_-]+)+$/.test(path)) {
      throw new Error('运行文件路径无效')
    }
    // Never follow a file or parent-directory link outside the checkout.
    const parts = path.split('/')
    for (let index = 1; index <= parts.length; index++) {
      if (lstatSync(join(root, ...parts.slice(0, index))).isSymbolicLink()) {
        throw new Error('运行文件路径不能包含链接')
      }
    }
    const stat = lstatSync(join(root, path))
    if (!stat.isFile()) throw new Error('运行文件不是普通文件')
    files.set(path, stat.size)
  }
  return files
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    if (process.argv.length !== 3) throw new Error('用法：node scripts/audit-mini-program-package.mjs <开发者工具导出报告.json>')
    const root = fileURLToPath(new URL('../', import.meta.url))
    const report = JSON.parse(readFileSync(resolve(process.argv[2]), 'utf8'))
    const result = auditPackageReport(report, currentRuntimeFiles(root))
    console.log(`代码依赖报告边界通过：${result.files} 个文件，${result.bytes} 字节；上传前仍须对最终配置重新编译核对。`)
  } catch (error) {
    // Do not dump parser input, environment values or private filesystem errors.
    console.error(error instanceof SyntaxError ? '导出报告不是有效 JSON'
      : error?.code ? '报告或当前运行文件无法读取' : error.message)
    process.exitCode = 1
  }
}
