import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发服务器把 /api 代理到后端 8080，避免跨域（CORS）问题
export default defineConfig({
  plugins: [vue()],
  css: {
    // 使用 Dart Sass 现代编译 API，避免 legacy-js-api 弃用告警
    preprocessorOptions: {
      scss: { api: 'modern-compiler' }
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        // 默认代理本地 Spring Boot；UI 回归时可用 VITE_API_TARGET 指向线上
        target: process.env.VITE_API_TARGET || 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    // 一体化打包：前端产物直接输出到后端的静态资源目录，
    // 由 Spring Boot 单端口 8080 托管，无需再单独启动前端服务。
    outDir: '../hearing-assist-backend-system/src/main/resources/static',
    emptyOutDir: true,
    rollupOptions: {
      output: {
        // V4.6：vue/axios 独立 vendor chunk，业务迭代时用户仍可复用浏览器长缓存；
        // 抽屉/管理台等低频重组件在 App.vue 中以 defineAsyncComponent 自动拆包。
        manualChunks: {
          vendor: ['vue', 'axios']
        }
      }
    }
  }
})