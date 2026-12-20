/**
 * 轻提示（Toast）—— 全局单例。
 *
 * 为什么需要它：
 *   改版前，系统对多数操作是「静默完成」的——
 *   保存清单、导出档案、复制文本、删除记录，点完之后界面毫无变化，
 *   用户不知道到底成没成。要确认只能自己去翻结果，用起来显得呆板。
 *
 * 设计取舍：
 *   · 不用 alert——阻塞式弹窗会把正在看的内容打断，且样式与系统割裂
 *   · 不用弹窗——这些操作不值得打断用户
 *   · Toast 放右上角，2.6 秒自动消失，可手动关闭；
 *     同一条消息重复触发时只保留一条，避免刷屏
 *
 * 无障碍：
 *   · 容器 role="status" + aria-live="polite"，读屏器会读出来
 *   · 「错误」级别改成 role="alert" + aria-live="assertive"
 *   · 尊重 prefers-reduced-motion（动画由 CSS 降级）
 */
import { readonly, ref } from 'vue'

/** 单条提示的存活时间 */
const DURATION = 2600

/** 当前显示的提示列表（只读，组件订阅它） */
const toasts = ref([])

let seq = 0

/**
 * 推一条提示。
 *
 * @param {string} message 提示文案（面向用户，不得含技术字样）
 * @param {'success'|'info'|'warn'|'error'} type 级别
 * @returns {number} 该条提示的 id，可用于手动关闭
 */
export function pushToast (message, type = 'success') {
  const text = String(message || '').trim()
  if (!text) return -1

  // 同文案的提示还在屏幕上时不再叠加，只把它的存活时间续上
  const dup = toasts.value.find((t) => t.message === text && t.type === type)
  if (dup) {
    dup.at = Date.now()
    dup.key++
    return dup.id
  }

  const id = ++seq
  toasts.value.push({ id, message: text, type, at: Date.now(), key: 0 })

  window.setTimeout(() => dismissToast(id), DURATION)
  return id
}

/** 关闭指定提示 */
export function dismissToast (id) {
  const i = toasts.value.findIndex((t) => t.id === id)
  if (i >= 0) toasts.value.splice(i, 1)
}

/** 便捷方法：成功 / 信息 / 警告 / 错误 */
export const toastSuccess = (m) => pushToast(m, 'success')
export const toastInfo = (m) => pushToast(m, 'info')
export const toastWarn = (m) => pushToast(m, 'warn')
export const toastError = (m) => pushToast(m, 'error')

/** 组件里通过它读列表 */
export const toastState = readonly(toasts)
