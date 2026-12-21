import { reactive } from 'vue'

/**
 * 课堂学习护航 · 跨面板转交总线（模块级单例）。
 *
 * 为什么不用 props/emit：转写回放区在 App 左栏，StudyPanel 挂在右栏第 5 个 tab，
 * 中间隔了 RecorderPanel/TranscriptTimeline/App 多层；一个只做「把这段转写送去整理」
 * 的动作不值得为每层组件加 emit 透传。模块单例 + nonce 让接收方 watch 到新转交即可。
 *
 * 只承载当前一次转交的内存文本，不做持久化；历史笔记由 StudyPanel 自己存 localStorage。
 */
export const studyHandoff = reactive({
  /** 每次转交 +1，StudyPanel watch 它来响应「相同文本再次发送」的情况 */
  nonce: 0,
  text: '',
  title: '',
  /** 来源标记，如 'replay'，用于接收端提示文案 */
  source: ''
})

/**
 * 把一段转写/笔记送入学习护航。
 * @param {string} text 转写原文
 * @param {string} [title] 选填标题
 * @param {string} [source] 来源标记
 * @returns {boolean} 文本有效并已接收返回 true
 */
export function handoffToStudy (text, title = '', source = 'replay') {
  const t = (text || '').trim()
  if (t.length < 20) return false
  studyHandoff.text = t.slice(0, 12000)
  studyHandoff.title = (title || '').trim().slice(0, 80)
  studyHandoff.source = source
  studyHandoff.nonce += 1
  return true
}
