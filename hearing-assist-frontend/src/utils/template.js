/**
 * 沟通清单的本地模板。
 *
 * 动机：听障用户每次去医院、办事要问的问题高度重复，但系统不知道哪些问过了、
 * 哪些没问清楚。这里的模板把「上次没问清楚的项」和「我自己加的问题」
 * 存到浏览器本地，下次进同一场景直接带进清单。
 *
 * 为什么存本地而不是建表：
 *   ① 这属于个人习惯，不是需要跨设备同步的数据；
 *   ② 存本地不引入新的隐私面（不上传任何清单内容）；
 *   ③ 建表要迁移与接口，这一轮不值得。
 *
 * 存储键：ha.template.<scene>
 * 内容：{ savedAt: ISO 时间, unanswered: string[], custom: string[] }
 */

/** 存储键前缀 */
const KEY_PREFIX = 'ha.template.'

/** 单场景模板最多记多少条，避免无限增长 */
const MAX_ITEMS = 30

function keyOf (scene) {
  return KEY_PREFIX + (scene || 'daily')
}

/**
 * 读取某场景的模板。
 *
 * @param {string} scene 场景键
 * @returns {{savedAt:string, unanswered:string[], custom:string[]}|null} 无模板返回 null
 */
export function loadTemplate (scene) {
  try {
    const raw = window.localStorage.getItem(keyOf(scene))
    if (!raw) return null
    const data = JSON.parse(raw)
    if (!data || typeof data !== 'object') return null
    return {
      savedAt: typeof data.savedAt === 'string' ? data.savedAt : '',
      unanswered: Array.isArray(data.unanswered) ? data.unanswered.filter((x) => typeof x === 'string') : [],
      custom: Array.isArray(data.custom) ? data.custom.filter((x) => typeof x === 'string') : []
    }
  } catch (e) {
    // 本地存储被禁用或数据损坏时按「没有模板」处理，不影响主流程
    return null
  }
}

/**
 * 保存某场景的模板。
 *
 * @param {string} scene 场景键
 * @param {{unanswered?:string[], custom?:string[]}} payload 要保存的内容
 * @returns {boolean} 是否保存成功
 */
export function saveTemplate (scene, payload) {
  try {
    const data = {
      savedAt: new Date().toISOString(),
      unanswered: (payload && Array.isArray(payload.unanswered) ? payload.unanswered : []).slice(0, MAX_ITEMS),
      custom: (payload && Array.isArray(payload.custom) ? payload.custom : []).slice(0, MAX_ITEMS)
    }
    window.localStorage.setItem(keyOf(scene), JSON.stringify(data))
    return true
  } catch (e) {
    // 存储写不进去（隐私模式、配额满）时静默失败：模板是增强项，不该打断沟通
    return false
  }
}

/**
 * 清除某场景的模板。
 *
 * @param {string} scene 场景键
 */
export function clearTemplate (scene) {
  try {
    window.localStorage.removeItem(keyOf(scene))
  } catch (e) {
    // 同上，清除失败不影响使用
  }
}

/**
 * 模板保存时间的中文短格式。
 *
 * @param {string} savedAt ISO 时间串
 * @returns {string} 形如 "12月8日 14:30"；解析失败返回空串
 */
export function formatSavedAt (savedAt) {
  if (!savedAt) return ''
  const d = new Date(savedAt)
  if (Number.isNaN(d.getTime())) return ''
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getMonth() + 1}月${d.getDate()}日 ${p(d.getHours())}:${p(d.getMinutes())}`
}
