import uni from '@dcloudio/vite-plugin-uni'
import { realpathSync } from 'node:fs'
import { resolve } from 'node:path'

// HBuilderX 浏览器预览将 /api 转发到本机后端；App 使用 common/api.js 指定的服务器地址。
export default { cacheDir: '.vite-cache', plugins: [uni()], server: { fs: { allow: [resolve('.'), realpathSync('node_modules')] }, proxy: { '/api': { target: 'http://192.0.2.1:3334', changeOrigin: true } } } }

