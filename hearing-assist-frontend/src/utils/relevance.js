/**
 * 必问清单的相关性排序。
 *
 * 动机：场景剧本里的必问项是固定的五到六条，但每个用户反复要问的东西不一样。
 * 听障用户去医院十次，每次被问到的可能是「费用」「什么时候出结果」「要不要带材料」，
 * 而不是剧本的第一条。把历史里反复出现的那类问题顶到前面，
 * 比每次照着五条从头念要省事得多。
 *
 * 为什么用显式主题表而不是模型：
 *   ① 当前大模型额度不可用，靠模型排序不可靠也不可测；
 *   ② 主题表是可审计的规则，命中与否能用 node 直接验证；
 *   ③ 主题词表小而稳定，比通用语义相似度更贴合这个固定场景域。
 *
 * 排序口径（写死在这里，便于单测钉死）：
 *   - 历史文本里某主题每命中一次计 1 分；
 *   - 一条问题命中的所有主题得分相加；
 *   - 得分高的排前面；同分保持原有顺序（稳定排序）；
 *   - 历史信号不足（总命中数 < 2）时完全不打乱原顺序。
 */

/** 主题规则表：主题键、中文名、匹配用正则 */
export const TOPIC_RULES = [
  { key: 'price', label: '费用', pattern: /价格|费用|多少钱|收费|花了|预算|贵不贵|便宜/ },
  { key: 'time', label: '时间', pattern: /几点|什么时候|多久|时间|分钟|小时|哪天|周几|期限|几天/ },
  { key: 'place', label: '地点', pattern: /哪里|在哪|地址|地点|窗口|楼层|位置|上门|几点到/ },
  { key: 'material', label: '材料', pattern: /材料|带什么|带好|证件|身份证|户口|证明|资料|发票/ },
  { key: 'process', label: '流程', pattern: /流程|手续|步骤|怎么办|办理|跑几趟|先.*后|怎么弄|流程是/ },
  { key: 'medicine', label: '用药', pattern: /药|吃几|剂量|饭前|饭后|服用|片/ },
  { key: 'result', label: '结果', pattern: /检查|化验|结果|报告|诊断|片子|CT|拍片/ },
  { key: 'refund', label: '退换', pattern: /退|换货|保修|质保/ },
  { key: 'ticket', label: '票务', pattern: /票|扫码|下车|末班|站台|候车|乘车/ },
  { key: 'contact', label: '联系方式', pattern: /电话|联系方式|微信|号码|怎么联系/ }
]

/** 历史信号不足时的阈值：命中总数少于这个值就保持原顺序 */
export const MIN_SIGNAL = 2

/** 一条问题得分达到多少才标注「你最近问过」 */
export const BOOST_THRESHOLD = 2

/**
 * 统计一段历史文本里各主题的命中次数。
 *
 * @param {string} text 历史文本（可拼接多条记录）
 * @returns {Object} 形如 {price: 3, time: 1}；无命中时为空对象
 */
export function countTopics (text) {
  const counts = {}
  if (!text || typeof text !== 'string') return counts
  for (const rule of TOPIC_RULES) {
    const hits = text.match(new RegExp(rule.pattern.source, 'g'))
    if (hits && hits.length) counts[rule.key] = hits.length
  }
  return counts
}

/**
 * 按历史相关性给必问项排序。
 *
 * @param {string[]} questions 原始问题列表
 * @param {string} historyText 该场景的历史文本（原文 + 摘要拼接）
 * @returns {Array<{q:string, score:number, topics:string[], boosted:boolean, index:number}>}
 *          顺序即为展示顺序，每项带得分、命中主题、是否标注，
 *          以及在原数组中的下标——下标必须保留，因为勾选状态按「场景:原下标」存储
 */
export function rankQuestions (questions, historyText) {
  const list = Array.isArray(questions) ? questions : []
  const counts = countTopics(historyText)
  const totalSignal = Object.keys(counts).reduce((sum, k) => sum + counts[k], 0)
  if (totalSignal < MIN_SIGNAL) {
    return list.map((q, index) => ({ q, score: 0, topics: [], boosted: false, index }))
  }
  const scored = list.map((q, index) => {
    const topics = TOPIC_RULES.filter((rule) => rule.pattern.test(String(q))).map((r) => r.key)
    const score = topics.reduce((sum, key) => sum + (counts[key] || 0), 0)
    return { q, score, topics, boosted: score >= BOOST_THRESHOLD, index }
  })
  // 稳定排序：得分高的在前，同分保持原顺序
  scored.sort((a, b) => (b.score - a.score) || (a.index - b.index))
  return scored.map(({ q, score, topics, boosted, index }) => ({ q, score, topics, boosted, index }))
}

/**
 * 命中的主题中文名，供界面提示「你最近问过费用类问题」。
 *
 * @param {string[]} topics 主题键数组
 * @returns {string} 逗号分隔的中文主题名；无命中返回空串
 */
export function topicLabels (topics) {
  if (!Array.isArray(topics) || !topics.length) return ''
  return TOPIC_RULES.filter((r) => topics.includes(r.key)).map((r) => r.label).join('、')
}
