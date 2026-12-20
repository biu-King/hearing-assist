/**
 * 界面文案的兜底净化。
 *
 * 为什么要在前端也做一遍：
 *   后端已经用 UserFacingError 把内部细节挡在接口之外，
 *   但前端的错误文案来自多个来源（后端 msg、浏览器异常、第三方脚本），
 *   只要有一处漏出去，用户就会在界面上看到「千帆」「account_overdue」
 *   这类对他毫无意义、只会让人困惑的字眼。
 *
 *   这里做一层与后端同口径的兜底：命中技术性标记就换成一句能照着做的提示，
 *   其余短句原样保留。宁可笼统，也不泄漏。
 */

/** 技术性标记：命中任意一个即判定该文案不可直接展示 */
const TECHNICAL = /千帆|文心|ERNIE|ernie|讯飞|星火|智谱|GLM|DeepSeek|deepseek|通义|千问|混元|月之暗面|供应商|大模型|模型|API|api|Key|key|token|Token|额度|欠费|overdue|account_overdue|invalid_model|熔断|降级|候选|上游|冷却|HTTP|http|status|error|Error|Exception|异常|SQL|sql|JSON|json|为空|NullPointer|stack|Stack|数据库|连接池/i

/** 单条文案的长度上限：超过多半是拼接出来的技术长句 */
const MAX_LENGTH = 60

/**
 * 把可能带技术细节的提示转成用户能读懂的一句。
 *
 * @param {string} text 原始提示
 * @param {string} [fallback] 兜底文案
 * @returns {string} 可展示的文案
 */
export function toUserMessage (text, fallback = '服务暂时不可用，请稍后重试') {
  if (text === null || text === undefined) return fallback
  const s = String(text).trim()
  if (!s) return fallback
  if (s.length > MAX_LENGTH) return fallback
  if (/[\r\n]/.test(s)) return fallback
  if (TECHNICAL.test(s)) return fallback
  return s
}

export default toUserMessage
