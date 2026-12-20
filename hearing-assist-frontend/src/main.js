import { createApp } from 'vue'
import App from './App.vue'
import './styles/global.scss'
import { vReveal, installRipple } from './composables/useMotion.js'

const app = createApp(App)

/* 全局动效：
   ① v-reveal —— 内容随滚动浮现（共享一个 IntersectionObserver）
   ② 点击涟漪 —— 事件委托，所有按钮自动获得按下反馈 */
app.directive('reveal', vReveal)
installRipple()

app.mount('#app')
