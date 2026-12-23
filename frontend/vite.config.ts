import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'node:path'

const proxy = {
  '/api': 'http://127.0.0.1:8080',
  '/form-api': {
    target: process.env.VITE_FORM_FILL_PROXY_TARGET || 'http://127.0.0.1:8000',
    changeOrigin: true,
    rewrite: (path: string) => path.replace(/^\/form-api/, ''),
  },
}

export default defineConfig({
  plugins: [vue()],
  // 依赖缓存放在项目内，避免写入只读的 node_modules
  cacheDir: path.resolve(import.meta.dirname, '.vite-cache'),
  resolve: {
    alias: {
      '@': path.resolve(import.meta.dirname, './src'),
    },
  },
  server: {
    host: '127.0.0.1',
    port: 5175,
    strictPort: true,
    proxy,
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
    strictPort: true,
    proxy,
  },
})
