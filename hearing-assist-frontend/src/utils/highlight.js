/**
 * 关键信息高亮（F7）：把对方原话里的时间、金额、剂量、日期、门牌等
 * 容易记错的信息标出来。
 *
 * 纯正则、无依赖：识别结果里的这些片段最需要用户一眼看到（几点复诊、
 * 吃几粒、多少钱、去几楼），高亮后在大字屏上更醒目。
 * 不追求完美分词——宁可漏掉一些，也不要错误高亮把正常文字切碎。
 */

/** 关键信息匹配：时间 / 日期 / 金额 / 剂量 / 楼层门牌 */
const HL_RE = new RegExp([
  // 时间：15:30、下午3点、三点半
  '\\d{1,2}[:：]\\d{2}',
  '(?:上午|下午|早上|晚上|中午)?\\d{1,2}点(?:半|\\d{1,2}分?)?',
  '[一二三四五六七八九十两]{1,3}点(?:半)?',
  // 日期：12月20日、明天、下周
  '\\d{1,2}月\\d{1,2}[日号]',
  '(?:今天|明天|后天|大后天|下周[一二三四五六日天]|本周[一二三四五六日天])',
  // 金额：138元、12.5块
  '\\d+(?:\\.\\d+)?\\s*(?:元|块钱|块)',
  // 剂量：一次两粒、一天3次、5毫升、2片
  '(?:每次|一次|一天|每日)?\\s*(?:\\d+(?:\\.\\d+)?|[一二两三四五六七八九十]+)\\s*(?:粒|片|袋|包|支|毫升|ml|mL|mg|克|g)',
  '(?:饭前|饭后|睡前|空腹)(?:服用|吃)?',
  '(?:每日|一天)\\s*[一二三四五六七八九十\\d]+\\s*次',
  // 楼层 / 门牌：二楼、3楼、2号窗口、302室
  '[一二三四五六七八九十\\d]+楼',
  '\\d+\\s*(?:号窗口|号|室|床)'
].join('|'), 'g')

/**
 * 把一段文本切成普通片段与高亮片段。
 * @param {string} text 原始文本
 * @returns {Array<{text:string, hit:boolean}>}
 */
export function splitHighlight (text) {
  const src = String(text == null ? '' : text)
  if (!src) return []
  const out = []
  let last = 0
  HL_RE.lastIndex = 0
  let m = HL_RE.exec(src)
  while (m) {
    if (m.index > last) out.push({ text: src.slice(last, m.index), hit: false })
    out.push({ text: m[0], hit: true })
    last = m.index + m[0].length
    // 零宽匹配保护：避免正则异常时死循环
    if (m[0].length === 0) HL_RE.lastIndex += 1
    m = HL_RE.exec(src)
  }
  if (last < src.length) out.push({ text: src.slice(last), hit: false })
  return out
}
