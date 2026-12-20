/**
 * 导出档案的文本构建（纯函数，无副作用）。
 *
 * 为什么单独抽出来：
 *   导出文件是这套工具里唯一「离开系统、交给别人看」的东西——
 *   拿着它的人可能是医生、家属或窗口工作人员，他们并不知道界面上
 *   哪些是真实记录、哪些是系统内置的示例。
 *   界面上的「示例」标签只解决本机用户的问题；
 *   一旦文本构建埋在 .vue 里，就没法用断言锁住，迟早会漏。
 *
 * 核心口径：**示例数据必须在导出文本里逐条标注，并在汇总处说明条数。**
 * 真实记录与示例混成一个数字，读者会默认「这些都是实际发生的对话」。
 */

/** 该条是否为模拟数据（依据 summaryJson 内的 _mock 标记） */
export function isMockItem (item) {
  return !!(item && item.summaryJson && item.summaryJson.includes('_mock'))
}

/** summaryJson 是字符串，解析失败时静默降级为 null */
export function parseSummary (json) {
  if (!json) return null
  try {
    return JSON.parse(json)
  } catch (e) {
    return null
  }
}

/** 摘要里的列表字段统一成字符串数组；只保留有内容的项 */
export function asList (value) {
  if (!value) return []
  const raw = Array.isArray(value) ? value : [value]
  return raw
    .map((v) => (typeof v === 'string' ? v : JSON.stringify(v)))
    .filter((v) => typeof v === 'string' && v.trim() !== '')
}

/**
 * 记录条数行：真实记录与示例数据分开报。
 *
 * 例：`记录条数：12 条真实记录 + 4 条示例数据`
 */
export function buildCountLine (items) {
  const list = Array.isArray(items) ? items : []
  const mockTotal = list.filter(isMockItem).length
  const realTotal = list.length - mockTotal
  if (!mockTotal) return `记录条数：${realTotal}`
  return `记录条数：${realTotal} 条真实记录 + ${mockTotal} 条示例数据`
}

/**
 * 逐条记录段落。
 *
 * 每条示例记录在标题后紧跟「（示例数据，非真实对话）」，
 * 读者扫一眼标题就知道这条不是真实发生的对话。
 */
export function buildRecordLines (items, formatFull) {
  const list = Array.isArray(items) ? items : []
  const lines = []
  list.forEach((item, index) => {
    const s = parseSummary(item.summaryJson)
    const mock = isMockItem(item)
    const text = String(item.transcript || '').trim()
    lines.push(`【${index + 1}】${formatFull(item.createdAt)}${mock ? '（示例数据，非真实对话）' : ''}`)
    // 原文为空时不能只写「（无）」——下面却列着概述与回复建议，读者会看不懂。
    // 说清是「原记录未保存原文」，才是诚实且能让人理解的表述。
    lines.push(text ? `原文：${text}` : '原文：原记录未保存原文（此条仅有整理结果）')
    if (s) {
      if (s.summary) lines.push(`概述：${s.summary}`)
      if (s.place || s.time) {
        lines.push(`时间：${s.time || '—'}　地点：${s.place || '—'}`)
      }
      if (s.key_request) lines.push(`核心诉求：${s.key_request}`)
      if (s.person) lines.push(`人物：${s.person}`)
      const todos = asList(s.todos)
      if (todos.length) lines.push(`待办：\n${todos.map((t) => `  - ${t}`).join('\n')}`)
      const replies = asList(s.reply_suggestions)
      if (replies.length) lines.push(`回复建议：\n${replies.map((t) => `  - ${t}`).join('\n')}`)
    }
    lines.push('-'.repeat(40), '')
  })
  return lines
}

/**
 * 示例数据的整体说明段落。
 *
 * 有示例数据时必须出现，且必须写清条数与「不反映实际沟通过程」。
 */
export function buildMockNotice (items) {
  const list = Array.isArray(items) ? items : []
  const mockTotal = list.filter(isMockItem).length
  if (!mockTotal) return []
  return [
    `注意：本档案含 ${mockTotal} 条示例数据（已在上方逐条标注「示例数据，非真实对话」），` +
    '仅用于演示系统功能，不反映实际沟通过程。',
    '-'.repeat(40),
    ''
  ]
}

/**
 * 组装完整导出文本。
 *
 * @param {Object} options
 * @param {Array}  options.items    当前筛选结果
 * @param {string} options.exportedAt 导出时间（已格式化）
 * @param {string} [options.keyword] 关键词筛选值
 * @param {Function} options.formatFull 时间格式化函数
 * @param {Array}  [options.coach]   沟通教练建议分组
 * @param {Array}  [options.checklistLines] 场景必问清单文本行
 * @returns {string} 完整档案文本
 */
export function buildExportText ({
  items = [],
  exportedAt = '',
  keyword = '',
  formatFull = (v) => String(v || '—'),
  coach = null,
  checklistLines = []
}) {
  const list = Array.isArray(items) ? items : []
  const lines = [
    '听障人士辅助沟通 · 沟通记录导出',
    `导出时间：${exportedAt}`,
    `${buildCountLine(list)}${keyword ? `（关键词：${keyword}）` : ''}`,
    '='.repeat(40),
    ''
  ]

  lines.push(...buildRecordLines(list, formatFull))
  lines.push(...buildMockNotice(list))

  // ---------- 沟通教练建议 ----------
  if (coach && typeof coach === 'object') {
    const groups = [
      { key: 'clarify', label: '建议追问的问题' },
      { key: 'missed', label: '尚未落实的事项' },
      { key: 'strategy', label: '下次沟通的改进建议' },
      { key: 'risk', label: '需要再次核对的信息' }
    ]
    const hasAny = groups.some((g) => Array.isArray(coach[g.key]) && coach[g.key].length)
    if (hasAny) {
      lines.push('【沟通教练建议】', '')
      groups.forEach((g) => {
        const list2 = asList(coach[g.key])
        if (!list2.length) return
        lines.push(`${g.label}：`)
        lines.push(list2.map((t) => `  - ${t}`).join('\n'))
        lines.push('')
      })
      lines.push('-'.repeat(40), '')
    }
  }

  // ---------- 场景必问清单 ----------
  const checklist = Array.isArray(checklistLines) ? checklistLines : []
  if (checklist.length) {
    lines.push('【场景必问清单】', '')
    lines.push(checklist.join('\n'))
    lines.push('-'.repeat(40), '')
  }

  lines.push('说明：本记录由系统自动整理，可能存在误差，请以对方原话为准。')
  return lines.join('\r\n')
}
