/**
 * 确认对话框 —— Promise 化的全局单例。
 *
 * 为什么要替换 window.confirm：
 *   浏览器原生弹窗是这套界面里最「呆板」的一环——
 *     · 样式由操作系统决定，与系统设计语言完全割裂
 *     · 阻塞整个渲染线程，录音波形都会卡住
 *     · 无法表达「这是可恢复的」还是「这是不可恢复的」
 *     · 读屏器读到的是一个没有上下文的对话框
 *
 * 用法（保持和 confirm 一样简单）：
 *   if (!(await confirmDialog({ message: '确定删除吗？' }))) return
 *
 * 关心点：
 *   · 删除类操作给 tone: 'danger'，确认按钮变红
 *   · 不可恢复的操作自动加一句提醒，可恢复的不吓唬人
 *   · Esc 取消、Enter 确认（焦点默认落在取消上，防误触）
 *   · 打开时把背景设为 inert，焦点锁在弹窗内
 */
import { readonly, ref } from 'vue'

/** 当前待确认的请求；null 表示没有弹窗 */
const request = ref(null)

let resolver = null
let seq = 0

/**
 * 弹出确认框。
 *
 * @param {Object} options
 * @param {string} options.message 主文案（要说清「做什么」）
 * @param {string} [options.title] 标题，默认「请确认」
 * @param {string} [options.detail] 补充说明（后果、影响范围）
 * @param {string} [options.confirmText] 确认按钮文案
 * @param {string} [options.cancelText] 取消按钮文案
 * @param {'default'|'danger'} [options.tone] 语气：danger 用于删除等不可恢复操作
 * @returns {Promise<boolean>} 用户选择结果
 */
export function confirmDialog (options = {}) {
  // 已有弹窗未关闭时，新的请求直接拒绝，避免叠成两层
  if (request.value) return Promise.resolve(false)

  return new Promise((resolve) => {
    resolver = resolve
    request.value = {
      id: ++seq,
      title: options.title || '请确认',
      message: options.message || '',
      detail: options.detail || '',
      confirmText: options.confirmText || '确定',
      cancelText: options.cancelText || '取消',
      tone: options.tone === 'danger' ? 'danger' : 'default'
    }
  })
}

/** 用户做了选择后由组件调用 */
export function settleConfirm (accepted) {
  const r = resolver
  resolver = null
  request.value = null
  if (r) r(!!accepted)
}

/** 组件订阅用 */
export const confirmState = readonly(request)
