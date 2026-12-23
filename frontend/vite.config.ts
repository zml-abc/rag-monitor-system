import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'node:path'

export default defineConfig(({ mode }) => {
  // 统一读取项目根目录 .env；只向配置暴露 VITE_ 前缀变量。
  const envDir = path.resolve(import.meta.dirname, '..')
  const env = loadEnv(mode, envDir, 'VITE_')
  const proxy = {
    '/api': 'http://127.0.0.1:8080',
    '/form-api': {
      target: env.VITE_FORM_FILL_PROXY_TARGET || process.env.VITE_FORM_FILL_PROXY_TARGET || 'http://127.0.0.1:8000',
      changeOrigin: true,
      rewrite: (path: string) => path.replace(/^\/form-api/, ''),
    },
  }
  return {
    envDir,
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
  }
})
