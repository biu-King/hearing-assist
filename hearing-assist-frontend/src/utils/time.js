/**
 * 时间格式化工具 —— 沟通时间轴上的时间表达。
 *
 * 为什么抽成独立模块：
 *  - 「会话时长」与「轮次停顿间隔」是两处独立的业务口径（一个算总长，
 *    一个算相邻轮次的差），写进组件里容易各算各的、阈值悄悄不一致；
 *  - 这类计算是纯函数式的（输入时间戳 → 输出文案），抽出来后
 *    可以直接用 node 跑，不需要浏览器与测试框架；
 *  - 口径集中在一处，后续要调整阈值（比如「超过几分钟算明显停顿」）
 *    只改一个地方。
 *
 * 全部使用本地时区显示：会话是用户当下正在经历的事，
 * 跨时区展示对听障用户没有意义，反而增加理解成本。
 */

/**
 * 明显停顿的阈值（分钟）。低于此值不提示，避免每轮都挂一个标签。
 *
 * 取 2 分钟而不是 1 分钟：一次正常的对话停顿（思考、翻找东西、
 * 对方组织语言）通常在一两分钟内，1 分钟就提示会变成噪音；
 * 超过 2 分钟才值得提醒用户「对方停了很久，可能在等你回应」。
 */
export const GAP_THRESHOLD_MINUTES = 2

/** 一天里的毫秒数 */
const MINUTE_MS = 60 * 1000

/**
 * 把后端返回的 LocalDateTime 字符串解析成 Date。
 * 后端格式是 "2026-12-08 09:12:00"，Safari 不认这种格式，
 * 需要把空格换成 T 才能被正确解析。
 *
 * @param {string|number|Date} value 时间值
 * @returns {Date|null} 解析失败返回 null
 */
export function parseLocalDateTime (value) {
  if (!value) return null
  if (value instanceof Date) {
    return Number.isNaN(value.getTime()) ? null : value
  }
  const text = String(value).trim()
  if (!text) return null
  const d = new Date(text.replace(' ', 'T'))
  return Number.isNaN(d.getTime()) ? null : d
}

/** 中文星期 */
const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

/**
 * 时间胶囊上的日期文字：月 + 日 + 星期。
 *
 * @param {string|number|Date} value 会话开始时间
 * @param {string} fallback 无有效时间时的占位文案
 * @returns {string} 形如 "12月8日 周二"
 */
export function formatStampDate (value, fallback = '本次沟通') {
  const d = parseLocalDateTime(value)
  if (!d) return fallback
  return `${d.getMonth() + 1}月${d.getDate()}日 ${WEEKDAYS[d.getDay()]}`
}

/**
 * 把分钟数写成中文时长：不足 1 分钟 / N 分钟 / N 小时 M 分。
 *
 * @param {number} minutes 分钟数（负数按 0 处理）
 * @returns {string} 形如 "不足 1 分钟" / "12 分钟" / "1 小时 5 分"
 */
export function formatDurationMinutes (minutes) {
  const mins = Math.max(0, Math.floor(minutes))
  if (mins < 1) return '不足 1 分钟'
  if (mins < 60) return `${mins} 分钟`
  const h = Math.floor(mins / 60)
  const m = mins % 60
  return m ? `${h} 小时 ${m} 分` : `${h} 小时`
}

/**
 * 会话时长：进行中算到当前时刻，已结束算到 endedAt。
 *
 * @param {string|number|Date} startedAt 开始时间
 * @param {string|number|Date} [endedAt] 结束时间；为空表示仍在进行
 * @param {Date} [now] 当前时刻（便于测试注入）
 * @returns {string} 时长文案；无有效开始时间时返回空串
 */
export function conversationDuration (startedAt, endedAt, now = new Date()) {
  const start = parseLocalDateTime(startedAt)
  if (!start) return ''
  const end = endedAt ? parseLocalDateTime(endedAt) : now
  if (!end) return ''
  return formatDurationMinutes((end.getTime() - start.getTime()) / MINUTE_MS)
}

/**
 * 相邻两轮之间的停顿间隔。
 *
 * 意义：听障用户最怕「对方说完了，我不知道是不是在等我回应」。
 * 停顿时长是不依赖模型、仅靠时间戳就能给出的信号。
 *
 * 阈值判定用「实际毫秒数」而非「取整后的分钟数」：
 * 80 秒取整是 1 分钟，但用户体感是"刚刚"，若按取整值判断会误显示
 * 「间隔 1 分钟」。必须真实时长达到阈值分钟数才提示。
 *
 * @param {string|number|Date} currentCreatedAt 当前轮时间
 * @param {string|number|Date} previousCreatedAt 上一轮时间
 * @param {number} [thresholdMinutes] 至少达到多少分钟才算明显停顿
 * @returns {string} 形如 "2 分钟"；不足阈值返回空串。
 *         只返回时长本身，「间隔」二字由界面模板补上，避免拼出「间隔 间隔 2 分钟」。
 */
export function gapBetween (currentCreatedAt, previousCreatedAt, thresholdMinutes = GAP_THRESHOLD_MINUTES) {
  const cur = parseLocalDateTime(currentCreatedAt)
  const prev = parseLocalDateTime(previousCreatedAt)
  if (!cur || !prev) return ''
  const elapsedMs = cur.getTime() - prev.getTime()
  if (elapsedMs < thresholdMinutes * MINUTE_MS) return ''
  return formatDurationMinutes(elapsedMs / MINUTE_MS)
}
