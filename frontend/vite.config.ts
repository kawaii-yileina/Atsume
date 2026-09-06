import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import { AntDesignVueResolver } from 'unplugin-vue-components/resolvers'

// 开发代理：前端统一走 /api 前缀，转发到后端 8101（context-path=/api）
export default defineConfig({
  plugins: [
    vue(),
    // AntD 按需自动引入：v4 为 CSS-in-JS，组件样式随组件自加载（编码要求 §5.6）
    Components({
      resolvers: [AntDesignVueResolver({ importStyle: false })],
      dts: true,
    }),
  ],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8101',
        changeOrigin: true,
      },
    },
  },
})
