/**
 * 高频场景常用语。
 *
 * 供「我说给对方听」一键填入并朗读：听障用户在就医、购物、出行等场景
 * 往往难以临场组织语言，点一下即可把准备好的句子大声说出来。
 * 全部是第一人称、礼貌、口语化的短句。
 */
export const PHRASE_GROUPS = [
  {
    key: 'medical',
    label: '就医',
    phrases: [
      '你好，我听力不好，请说话慢一点，或者写下来给我看。',
      '我想挂号看医生，请问在哪里排队？',
      '我这个情况需要做哪些检查？大概多少钱？',
      '这个药一天吃几次、一次几粒？饭前还是饭后？',
      '麻烦您把注意事项写下来给我，谢谢。'
    ]
  },
  {
    key: 'shopping',
    label: '购物',
    phrases: [
      '你好，我听力不好，麻烦把价格写给我看。',
      '这个多少钱？可以便宜一点吗？',
      '请问可以扫码付款吗？',
      '我想换一个尺码 / 换个颜色，可以吗？',
      '麻烦给我开一张发票，谢谢。'
    ]
  },
  {
    key: 'travel',
    label: '出行',
    phrases: [
      '你好，我要去这个地方，请问怎么走？',
      '下一班车大概几点到？',
      '麻烦您到站的时候提醒我一下，谢谢。',
      '我听力不好，请把换乘路线写给我看。',
      '请问洗手间在哪里？'
    ]
  },
  {
    key: 'service',
    label: '办事',
    phrases: [
      '你好，我听力不好，我们写纸条沟通可以吗？',
      '我需要办理这个业务，请问要带哪些材料？',
      '请问我需要填哪几张表？可以帮我指一下吗？',
      '麻烦把办理流程和所需材料写给我，谢谢。',
      '这个要多久能办好？可以留个电话或短信通知我吗？'
    ]
  },
  {
    key: 'daily',
    label: '日常',
    phrases: [
      '你好，请说慢一点，我听力不太好。',
      '麻烦再说一遍，可以吗？',
      '请把重要的内容写给我看，谢谢。',
      '我听不清楚，麻烦你大声一点。',
      '谢谢你，辛苦了。'
    ]
  }
]

/**
 * 表达预测（F1 的 L1 层）：意图 → 句式变体。
 *
 * 为什么单独放一份而不复用 PHRASE_GROUPS：常用语是「用户主动挑一句」，
 * 这里是「根据已经打出的字猜他接下来要说什么」，匹配键是关键词而不是分类。
 * 两者结构不同，硬合并会让常用语列表被候选句污染。
 *
 * scenes 用 ContextBar 的 5 个场景 key；关键词命中即视为该意图。
 * 所有句子都是第一人称、可直接朗读的完整句。
 */
export const SUGGEST_INTENTS = [
  {
    key: 'medical-register',
    scenes: ['medical'],
    keywords: ['挂号', '看病', '医生', '检查', '内科', '门诊'],
    phrases: [
      '我想挂号看医生，请问在哪里排队？',
      '我需要做哪些检查？大概要多少钱？',
      '我这个情况要挂哪个科？'
    ]
  },
  {
    key: 'medical-dizzy',
    scenes: ['medical'],
    keywords: ['头晕', '头', '晕', '眩'],
    phrases: [
      '我头晕得厉害，想挂内科看一下。',
      '我头晕有一段时间了，需要做哪些检查？',
      '我头晕的时候还会恶心，需要告诉医生吗？'
    ]
  },
  {
    key: 'medical-pain',
    scenes: ['medical'],
    keywords: ['疼', '痛', '难受', '不舒服'],
    phrases: [
      '我这里疼，请问应该挂哪个科？',
      '这个疼已经好几天了，需要吃什么药？',
      '疼起来的时候我该注意什么？'
    ]
  },
  {
    key: 'medical-medicine',
    scenes: ['medical', 'shopping'],
    keywords: ['药', '过敏', '剂量', '吃几'],
    phrases: [
      '我对这种药过敏，麻烦您换一种。',
      '这个药一天吃几次、一次几粒？饭前还是饭后？',
      '麻烦您把用量和注意事项写下来给我，谢谢。'
    ]
  },
  {
    key: 'medical-fever',
    scenes: ['medical'],
    keywords: ['发烧', '发热', '感冒', '咳嗽', '嗓子'],
    phrases: [
      '我发烧咳嗽两天了，需要做检查吗？',
      '大概多久能好？需要复诊吗？',
      '麻烦您把注意事项写给我，谢谢。'
    ]
  },
  {
    key: 'shopping-price',
    scenes: ['shopping'],
    keywords: ['多少', '价格', '贵', '便宜', '钱'],
    phrases: [
      '请问这个多少钱？可以便宜一点吗？',
      '这个价格包含哪些东西？',
      '可以扫码付款吗？'
    ]
  },
  {
    key: 'shopping-size',
    scenes: ['shopping'],
    keywords: ['尺码', '换', '颜色', '大小', '试'],
    phrases: [
      '我想换一个尺码，可以吗？',
      '这个有别的颜色吗？',
      '不合适的话可以退换吗？'
    ]
  },
  {
    key: 'shopping-invoice',
    scenes: ['shopping'],
    keywords: ['发票', '付款', '扫码', '收据'],
    phrases: [
      '麻烦给我开一张发票，谢谢。',
      '请问可以扫码付款吗？',
      '我已经付款了，麻烦您看一下。'
    ]
  },
  {
    key: 'transport-way',
    scenes: ['transport'],
    keywords: ['怎么', '在哪', '路', '站', '地铁', '公交'],
    phrases: [
      '请问去这个地方怎么走？',
      '我听力不好，麻烦您把路线写下来给我。',
      '大概要走多久？'
    ]
  },
  {
    key: 'transport-time',
    scenes: ['transport'],
    keywords: ['几点', '多久', '班', '车', '到站'],
    phrases: [
      '下一班车大概几点到？',
      '麻烦您到站的时候提醒我一下，谢谢。',
      '这趟车到这个地方要多久？'
    ]
  },
  {
    key: 'gov-material',
    scenes: ['government'],
    keywords: ['材', '办', '流程', '表', '带什么'],
    phrases: [
      '我需要办理这个业务，要带哪些材料？',
      '请问我需要填哪几张表？可以帮我指一下吗？',
      '麻烦把办理流程写给我，谢谢。'
    ]
  },
  {
    key: 'gov-time',
    scenes: ['government'],
    keywords: ['多久', '通知', '取', '领', '办好'],
    phrases: [
      '这个要多久能办好？',
      '可以留个电话或短信通知我吗？',
      '办好之后我来这里取吗？'
    ]
  },
  {
    key: 'daily-help',
    scenes: ['daily', 'medical', 'shopping', 'transport', 'government'],
    keywords: ['帮', '救', '报警', '求助', '110', '120', '晕倒', '走失'],
    phrases: [
      '我听力不好，现在需要帮助，麻烦您帮我一下。',
      '请帮我拨打 110 或联系我的家人，谢谢。',
      '我可以说不清楚，麻烦您看着我写的内容，谢谢。'
    ]
  },
  {
    key: 'transport-taxi',
    scenes: ['transport'],
    keywords: ['打车', '出租', '网约车', '导航', '地址', '送'],
    phrases: [
      '我要去这个地方，麻烦您帮我指一下路。',
      '请把目的地地址写给我，我拿给司机看。',
      '到了麻烦您提醒我一下，谢谢。'
    ]
  },
  {
    key: 'transport-wc',
    scenes: ['transport', 'shopping', 'daily', 'medical', 'government'],
    keywords: ['厕所', '洗手间', '卫生间', '出口', '电梯', '楼梯'],
    phrases: [
      '请问洗手间在哪里？麻烦您指一下。',
      '请问出口往哪边走？',
      '请问电梯 / 楼梯在哪里？'
    ]
  },
  {
    key: 'shopping-pharmacy',
    scenes: ['shopping', 'medical'],
    keywords: ['买药', '药店', '退烧', '止痛', '感冒', '处方'],
    phrases: [
      '我想买这个药，请问一天吃几次、一次吃多少？',
      '这个药需要处方吗？有别的可以替代的吗？',
      '麻烦把用法和注意事项写给我，谢谢。'
    ]
  },
  {
    key: 'gov-insurance',
    scenes: ['government'],
    keywords: ['医保', '报销', '社保', '异地就医', '异地医保', '备案', '理赔'],
    phrases: [
      '请问医保报销需要准备哪些材料？',
      '我想办理异地就医备案，请问流程是什么？',
      '请问报销比例和到账时间是多少？'
    ]
  },
  {
    key: 'gov-id',
    scenes: ['government'],
    keywords: ['身份证', '户口', '社保', '医保', '证明', '复印件'],
    phrases: [
      '请问办这个需要带身份证和复印件吗？',
      '我带的材料够不够？还缺什么？',
      '麻烦把还需要的材料写给我，谢谢。'
    ]
  },
  {
    key: 'daily-hearing',
    scenes: ['daily', 'medical', 'shopping', 'transport', 'government'],
    keywords: ['听', '聋', '慢', '重复', '再说', '写'],
    phrases: [
      '你好，我听力不好，请说慢一点。',
      '麻烦您再说一遍，可以吗？',
      '请把重要的内容写给我看，谢谢。'
    ]
  }
]

/** 去掉句尾标点，避免拼接出「我想挂号？，可以…」这种读不通的句子 */
function trimTail (text) {
  return String(text || '').trim().replace(/[。！？，、；：,.!?;:]+$/, '')
}

/**
 * 本地候选（L1 + L2）：同步返回，50ms 内出结果，断网也能用。
 *
 * 排序规则：场景内命中的意图 > 跨场景命中 > 上文确认句 > 通用补全。
 * 只取 3 条本地候选，把余下的位置留给服务端模型候选（合并后最多 5 条）。
 *
 * @param {string} text 输入框已有文字
 * @param {string} scene 场景 key
 * @param {string[]} contextPoints 当前会话最近几轮的核心诉求
 * @returns {Array<{text:string, source:string, score:number}>}
 */
export function suggestLocal (text, scene, contextPoints = []) {
  const input = String(text || '').trim()
  // 单个汉字也出候选：验收标准就是「输入『头』要能看到头晕相关的句子」，
  // 中文一个字已经足以表达意图，此时按 2 字门槛卡住反而帮不上忙。
  if (input.length < 1) return []

  const scored = []
  for (const intent of SUGGEST_INTENTS) {
    const hits = intent.keywords.filter((k) => input.includes(k))
    if (!hits.length) continue
    const inScene = !scene || intent.scenes.includes(scene)
    // 命中场景的意图排前面；跨场景命中也保留，只是降权
    const base = inScene ? 0.9 : 0.66
    // 「输入越多越精准」：命中关键词越多、越长，意图越明确，得分越高。
    // 例如「头」只命中 1 个单字关键词，而「我头晕恶心」同时命中多个，
    // 后者应当把更贴切的句式排到前面。上限 0.98，不压过服务端高分候选。
    const matchedLen = hits.reduce((sum, k) => sum + k.length, 0)
    const precision = Math.min(0.08, Math.min(0.04, (hits.length - 1) * 0.03) + Math.min(0.04, matchedLen * 0.006))
    intent.phrases.forEach((p, i) => {
      scored.push({ text: p, source: 'local', score: Math.min(0.98, base + precision - i * 0.03), _g: intent.key })
    })
  }

  const head = trimTail(input)
  // 输入越长说明用户已经把话说具体了，通用补全只做兜底，降低权重避免挤掉意图句
  const genericBase = input.length >= 6 ? 0.38 : 0.45
  const generic = [
    `${head}，可以麻烦您写下来给我看吗？`,
    `${head}，麻烦您说慢一点，我听力不太好。`
  ]
  generic.forEach((p, i) => {
    scored.push({ text: p, source: 'local', score: genericBase - i * 0.02, _g: '__generic' })
  })

  for (const point of contextPoints.slice(-3)) {
    const p = String(point || '').trim()
    if (p.length < 2 || p.length > 24) continue
    // 上文确认句排在意图句式之后、通用补全之前：
    // 意图命中的句子信息量最大，上文次之，通用补全只是不掉底。
    scored.push({ text: `${trimTail(p)}，麻烦您再确认一下，好吗？`, source: 'context', score: 0.58, _g: '__context' })
  }

  // 多样性重排：同一意图簇最多取 2 条，保证候选覆盖多个方向（用户要「好几个方向可选」）
  const seen = new Set()
  const perGroup = new Map()
  const picked = []
  for (const c of scored.sort((a, b) => b.score - a.score)) {
    if (seen.has(c.text)) continue
    const group = c._g || c.text
    if ((perGroup.get(group) || 0) >= 2) continue
    seen.add(c.text)
    perGroup.set(group, (perGroup.get(group) || 0) + 1)
    const { _g, ...rest } = c
    picked.push(rest)
    if (picked.length >= 3) break
  }
  return picked
}
