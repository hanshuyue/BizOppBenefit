import { after, before, test } from 'node:test'
import assert from 'node:assert/strict'
import { readdir, readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { createServer } from 'vite'
import { createApp } from 'vue'

let server, app
before(async () => {
  server = await createServer({ configFile: false, cacheDir: 'node_modules/.vite-test-cache', server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  const { installElementComponents } = await server.ssrLoadModule('/src/element.ts')
  app = createApp({})
  installElementComponents(app)
})
after(async () => { await server?.close() })

async function vueFiles(dir) {
  const files = []
  for (const entry of await readdir(dir, { withFileTypes: true })) {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) files.push(...await vueFiles(path))
    else if (entry.name.endsWith('.vue')) files.push(path)
  }
  return files
}

test('所有模板使用的 Element Plus 组件和加载指令均已注册', async () => {
  const missing = []
  for (const path of await vueFiles('src')) {
    const source = await readFile(path, 'utf8')
    for (const [, tag] of source.matchAll(/<\s*(el-[a-z][a-z0-9-]*)\b/g)) {
      const name = tag.split('-').map(part => part[0].toUpperCase() + part.slice(1)).join('')
      if (!app.component(name)) missing.push(`${path}: ${tag}`)
    }
    if (/\bv-loading(?:\s|=|>)/.test(source) && !app.directive('loading')) missing.push(`${path}: v-loading`)
  }
  assert.deepEqual([...new Set(missing)], [])
})
