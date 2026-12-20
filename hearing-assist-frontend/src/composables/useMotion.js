/**
 * 全局动效引擎：滚动浮现 + 点击涟漪
 *
 * 为什么要做成「全局指令 + 事件委托」而不是每个组件各写一遍：
 *  · 滚动浮现需要 IntersectionObserver，每个组件 new 一个会白占资源，
 *    一个共享实例 + observe/unobserve 就够；
 *  · 点击涟漪如果在每个按钮上绑 @click，改造面太大，
 *    事件委托挂一次，所有按钮自动获得，新加的按钮也不用再管。
 *
 * 无障碍底线：prefers-reduced-motion 打开时，两者全部让路——
 * 浮现直接归位（绝不能把内容藏住），涟漪不生成。
 */

const REDUCED =
  typeof window !== 'undefined' &&
  window.matchMedia &&
  window.matchMedia('(prefers-reduced-motion: reduce)').matches

/** 共享的视口观察器；null 表示尚未创建或环境不支持 */
let observer = null

function getObserver () {
  if (observer || typeof IntersectionObserver === 'undefined') return observer
  observer = new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue
        entry.target.classList.add('is-in')
        // 只做一次：再次滚回来时不应重新播放入场
        observer.unobserve(entry.target)
      }
    },
    {
      // 底部先露出 12% 就触发，等元素完全进入才动会显得迟钝
      rootMargin: '0px 0px -12% 0px',
      threshold: 0.05
    }
  )
  return observer
}

/**
 * v-reveal：元素随滚动浮现
 * 用法：<div v-reveal> 或 <div v-reveal="{ delay: 80 }">
 */
export const vReveal = {
  mounted (el, binding) {
    el.classList.add('reveal')

    // 关闭动效：直接可见，且不注册观察
    if (REDUCED || typeof IntersectionObserver === 'undefined') {
      el.classList.add('is-in')
      return
    }

    const delay = Number(binding?.value?.delay || 0)
    if (delay > 0) el.style.transitionDelay = `${delay}ms`

    getObserver()?.observe(el)
  },
  unmounted (el) {
    observer?.unobserve(el)
  }
}

/* 只有这些交互控件值得一圈涟漪：
   主按钮、次级按钮、可点卡片、导航项、页签。
   给整个页面都加涟漪会让界面显得「到处在冒泡」。 */
const RIPPLE_SELECTOR = [
  '.btn',
  '.is-clickable',
  '.app-nav__item',
  '.seg__item',
  '.out__tab',
  '.account__item',
  '.quick-record'
].join(',')

function spawnRipple (host, clientX, clientY) {
  const rect = host.getBoundingClientRect()
  if (!rect.width || !rect.height) return

  const size = Math.max(rect.width, rect.height) * 2.1
  const ink = document.createElement('span')
  ink.className = 'ripple-ink'
  ink.style.width = `${size}px`
  ink.style.height = `${size}px`
  ink.style.left = `${clientX - rect.left - size / 2}px`
  ink.style.top = `${clientY - rect.top - size / 2}px`

  host.appendChild(ink)
  // 与 global.scss 里 rippleOut 的时长对齐，动画结束即回收
  window.setTimeout(() => ink.remove(), 600)
}

/**
 * 安装点击涟漪（事件委托，一次即可）
 * 用 pointerdown 而不是 click：按下那一刻就该有反馈，
 * 等 click 要等手指抬起，感觉会「慢半拍」。
 */
export function installRipple () {
  if (REDUCED || typeof document === 'undefined') return

  document.addEventListener(
    'pointerdown',
    (event) => {
      // 只响应主键；右键菜单不应留下涟漪
      if (event.button !== 0) return

      const target = event.target
      if (!(target instanceof Element)) return

      const host = target.closest(RIPPLE_SELECTOR)
      if (!host) return
      if (host.disabled || host.getAttribute('aria-disabled') === 'true') return
      // 明确标了不想要涟漪的地方（如整块可滚动的列表）跳过
      if (host.dataset.noRipple === 'true') return

      spawnRipple(host, event.clientX, event.clientY)
    },
    { passive: true }
  )
}
