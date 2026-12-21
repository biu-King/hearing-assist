<template>
  <section class="sn" aria-label="课堂学习护航">
    <div class="sn__notice">
      <strong>专为听课设计：</strong>把课堂实时字幕、网课/讲座转写或课后笔记粘贴进来，AI 帮你整理成课堂脉络、核心知识点、作业截止项、复习自测卡和可直接发给老师的提问话术。所有内容只依据你提供的文本，不编造老师没讲过的信息。
    </div>

    <div v-if="handoffInfo" class="sn__handoff" role="status">
      <span class="sn__handoff-text">📥 {{ handoffInfo }}</span>
      <button type="button" class="sn__handoff-x" aria-label="关闭转入提示" @click="handoffInfo = ''">×</button>
    </div>

    <details class="sn__history">
      <summary class="sn__history-summary">
        <span>📚 我的本机笔记库（{{ history.length }}/{{ HISTORY_LIMIT }}）</span>
        <span v-if="dueTotal" class="sn__history-due">{{ dueTotal }} 张复习卡到期</span>
      </summary>
      <ul v-if="history.length" class="sn__history-list">
        <li v-for="h in history" :key="h.id" class="sn__history-item" :class="{ 'is-active': h.id === activeId }">
          <button type="button" class="sn__history-open" @click="openHistory(h)">
            <span class="sn__history-title">{{ h.title || '未命名课堂笔记' }}</span>
            <span class="sn__history-meta">
              {{ formatTime(h.createdAt) }} · {{ (h.note && h.note.reviewCards ? h.note.reviewCards.length : 0) }} 张复习卡
            </span>
          </button>
          <button type="button" class="sn__history-del" aria-label="删除这份笔记" @click="deleteHistory(h.id)">删除</button>
        </li>
      </ul>
      <p v-else class="sn__history-empty">还没有保存的笔记。每次生成后会自动存到这台设备的浏览器里，不会上传服务器。</p>
    </details>

    <label class="sn__label" for="sn-title">课程名称（选填）</label>
    <input
      id="sn-title"
      v-model="title"
      class="sn__input"
      type="text"
      maxlength="80"
      placeholder="例如：高等数学 · 第三章 导数的应用"
    />

    <label class="sn__label" for="sn-text">课堂转写 / 笔记原文</label>
    <textarea
      id="sn-text"
      v-model="text"
      class="sn__textarea"
      rows="7"
      maxlength="12000"
      placeholder="把录音转写、网课字幕或课堂笔记粘贴到这里（至少 20 个字）。内容越长，整理出的脉络和复习卡越完整。"
    ></textarea>
    <div class="sn__meta"><span :class="{ 'sn__meta-warn': text.length >= 11800 }">{{ text.length }}/12000</span></div>

    <div class="sn__actions">
      <button
        type="button"
        class="sn__btn sn__btn--primary"
        :disabled="loading || text.trim().length < 20"
        @click="generate"
      >
        {{ loading ? '正在整理课堂笔记…' : '生成课堂笔记' }}
      </button>
      <button type="button" class="sn__btn" :disabled="loading" @click="fillExample">填入示例课堂稿</button>
      <button type="button" class="sn__btn sn__btn--ghost" :disabled="loading" @click="clearAll">清空</button>
    </div>
    <p class="sn__hint">智能整理约需 5–20 秒；模型不可用时自动改用规则提取，不会让你白等。</p>
    <p v-if="error" class="sn__error" role="alert">{{ error }}</p>

    <div v-if="note" class="sn__result">
      <div v-if="note._degraded" class="sn__banner" role="status">
        {{ note._degradedReason || '当前为规则提取结果（智能服务暂不可用），可稍后重新生成。' }}
      </div>

      <div class="sn__head-card">
        <h3 class="sn__note-title">{{ note.title || '课堂学习笔记' }}</h3>
        <p v-if="note.summary" class="sn__summary">{{ note.summary }}</p>
        <div class="sn__mini-actions">
          <button type="button" class="sn__btn sn__btn--small" @click="copyMarkdown">
            {{ copied === 'md' ? '✓ 已复制' : '复制 Markdown 笔记' }}
          </button>
          <button type="button" class="sn__btn sn__btn--small" @click="downloadMarkdown">导出 .md 文件</button>
        </div>
      </div>

      <div v-if="note.outline && note.outline.length" class="sn__card">
        <div class="sn__card-title">① 课堂脉络</div>
        <ol class="sn__outline">
          <li v-for="(item, i) in note.outline" :key="'o' + i">{{ item }}</li>
        </ol>
      </div>

      <div v-if="note.keyPoints && note.keyPoints.length" class="sn__card">
        <div class="sn__card-title">② 核心知识点</div>
        <ul class="sn__points">
          <li v-for="(p, i) in note.keyPoints" :key="'k' + i">
            <span class="sn__point-no" aria-hidden="true">{{ i + 1 }}</span>
            <span>{{ p }}</span>
          </li>
        </ul>
      </div>

      <div v-if="note.assignments && note.assignments.length" class="sn__card sn__card--todo">
        <div class="sn__card-title">③ 作业 / 考试 / 截止事项</div>
        <ul class="sn__todos">
          <li v-for="(a, i) in note.assignments" :key="'a' + i">
            <label class="sn__todo">
              <input v-model="doneAssignments[i]" type="checkbox" />
              <span :class="{ 'is-done': doneAssignments[i] }">
                {{ a.task }}
                <em v-if="a.due" class="sn__due">⏰ {{ a.due }}</em>
              </span>
            </label>
          </li>
        </ul>
      </div>

      <div v-if="note.reviewCards && note.reviewCards.length" class="sn__card sn__card--review">
        <div class="sn__review-bar">
          <div class="sn__card-title sn__review-title">④ 复习自测卡（先自己回答，再点开核对）</div>
          <div class="sn__review-tools">
            <span class="sn__review-count" :class="{ 'is-due': dueCount > 0 }">待复习 {{ dueCount }}/{{ note.reviewCards.length }}</span>
            <label class="sn__review-filter">
              <input type="checkbox" v-model="onlyDue" />
              只看待复习
            </label>
          </div>
        </div>
        <div class="sn__cards">
          <details v-for="item in visibleCards" :key="'c' + item.idx" class="sn__flash">
            <summary>
              <span class="sn__flash-q">Q{{ item.idx + 1 }} · {{ item.card.q }}</span>
              <span class="sn__flash-due" :class="{ 'is-due': isDue(item.idx) }">{{ dueLabel(item.idx) }}</span>
              <span class="sn__flash-hint">点击看答案</span>
            </summary>
            <p class="sn__flash-a">{{ item.card.a }}</p>
            <div class="sn__rate">
              <span class="sn__rate-label">看完自评：</span>
              <button type="button" class="sn__rate-btn sn__rate-btn--bad" @click="rateCard(item.idx, 'again')">😵 不会</button>
              <button type="button" class="sn__rate-btn sn__rate-btn--mid" @click="rateCard(item.idx, 'hard')">🤔 模糊</button>
              <button type="button" class="sn__rate-btn sn__rate-btn--good" @click="rateCard(item.idx, 'good')">😎 记住</button>
              <span v-if="scheduleOf(item.idx)" class="sn__rate-next">下次复习：{{ formatDue(scheduleOf(item.idx).due) }}</span>
            </div>
          </details>
          <p v-if="!visibleCards.length" class="sn__review-done">🎉 本轮复习卡都已安排到后续日期。取消「只看待复习」可查看全部卡片。</p>
        </div>
      </div>

      <div v-if="note.questions && note.questions.length" class="sn__card">
        <div class="sn__card-title">⑤ 课后值得弄清的问题</div>
        <ul class="sn__list">
          <li v-for="(q, i) in note.questions" :key="'q' + i">{{ q }}</li>
        </ul>
      </div>

      <div v-if="note.askTeacher && note.askTeacher.length" class="sn__card sn__card--speak">
        <div class="sn__card-title">⑥ 发给老师 / 同学的提问话术</div>
        <div v-for="(q, i) in note.askTeacher" :key="'t' + i" class="sn__phrase">
          <p class="sn__phrase-text">{{ q }}</p>
          <div class="sn__mini-actions">
            <button type="button" class="sn__btn sn__btn--small" @click="speak(q)">🔊 朗读</button>
            <button type="button" class="sn__btn sn__btn--small" @click="copyText(q, 'ask' + i)">
              {{ copied === 'ask' + i ? '✓ 已复制' : '复制' }}
            </button>
          </div>
        </div>
      </div>

      <div class="sn__card sn__card--ask">
        <div class="sn__card-title">⑦ 就这份课堂内容追问（答案只依据上方原文，附原句核对）</div>
        <div v-if="note.questions && note.questions.length" class="sn__ask-suggest">
          <button
            v-for="(q, i) in note.questions.slice(0, 3)"
            :key="'sq' + i"
            type="button"
            class="sn__chip"
            :disabled="askLoading"
            @click="askQuestion = q; runAsk()"
          >
            {{ q }}
          </button>
        </div>
        <div class="sn__ask-row">
          <input
            v-model="askQuestion"
            class="sn__input sn__ask-input"
            type="text"
            maxlength="200"
            placeholder="例如：极值和最值到底有什么区别？"
            @keyup.enter="runAsk"
          />
          <button
            type="button"
            class="sn__btn sn__btn--primary sn__ask-submit"
            :disabled="askLoading || askQuestion.trim().length < 2 || text.trim().length < 20"
            @click="runAsk"
          >
            {{ askLoading ? '检索原文中…' : '提问' }}
          </button>
        </div>
        <p v-if="askError" class="sn__error" role="alert">{{ askError }}</p>
        <div v-if="askResult" class="sn__answer" :class="{ 'is-degraded': askResult._degraded }">
          <p class="sn__answer-text">{{ askResult.answer }}</p>
          <div v-if="askResult.quotes && askResult.quotes.length" class="sn__quotes">
            <div class="sn__quotes-title">📎 原文依据（{{ askResult.quotes.length }}）</div>
            <blockquote v-for="(qq, i) in askResult.quotes" :key="'qz' + i" class="sn__quote">{{ qq }}</blockquote>
          </div>
          <div v-if="askResult._degraded" class="sn__answer-note">
            {{ askResult._degradedReason || '当前为原文句子检索的降级结果。' }}
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { fetchStudyAsk, fetchStudyNotes } from '../api/extension.js'
import { speakSmart } from '../utils/speech.js'
import { studyHandoff } from '../utils/studyHandoff.js'

const HISTORY_KEY = 'ha_study_notes_v1'
const REVIEW_KEY = 'ha_study_review_v1'
const HISTORY_LIMIT = 10
const DAY_MS = 24 * 60 * 60 * 1000
// 简化间隔重复：记住 → 1/3/7/15/30 天逐级拉长；模糊 → 次日再见；不会 → 10 分钟后重测
const GOOD_INTERVALS_DAYS = [1, 3, 7, 15, 30]

const EXAMPLE_TEXT = [
  '同学们好，今天我们讲第三章的重点：导数的应用。首先回顾导数的定义：函数在某一点的导数，是函数增量与自变量增量之比在自变量增量趋近于零时的极限，它的几何意义是曲线在该点的切线斜率。',
  '导数应用的第一个方面是判断函数的单调性。结论是：在某个区间内，如果导数大于零，函数在这个区间单调递增；如果导数小于零，函数单调递减；导数等于零的点称为驻点，需要进一步判断是不是极值点。',
  '第二个方面是求极值与最值。求极值的步骤是：第一步求定义域并求导，第二步令导数等于零求出驻点以及导数不存在的点，第三步用一阶导数在点两侧的符号变化判断极大值还是极小值，最后比较区间端点的函数值得到最大值和最小值。',
  '这里要特别注意一个易错点：驻点不一定是极值点，例如 y 等于 x 的三次方，在 x 等于 0 处导数为零，但它不是极值点。',
  '下面讲一个实际应用例题：用一块边长为 2 米的正方形铁皮，四角各剪去一个相同的小正方形，折成一个无盖长方体盒子，问剪去的小正方形边长为多少时盒子容积最大。设边长为 x，容积 V 等于 x 乘以括号 2 减 2x 的平方，定义域是 0 小于 x 小于 1，对 V 求导并令导数为零，可以得到 x 等于三分之一米时容积最大，最大容积是二十七分之三十二立方米。',
  '本节课的重点就这些。课后作业：完成教材习题 3-2 的第 1、3、5 题，以及习题 3-3 的第 2 题；下周三上课前提交到课程平台，周五小测会包含单调性判断和一道最值应用题，请大家提前复习。'
].join('')

const title = ref('')
const text = ref('')
const loading = ref(false)
const error = ref('')
const note = ref(null)
const doneAssignments = ref([])
const copied = ref('')
let copyTimer = null

// ---- 二期：本机笔记库 / 间隔复习 / 转写转交 / 本课追问 ----
const history = ref([]) // [{id,title,createdAt,text,note}]
const activeId = ref('')
const reviewMap = ref({}) // { [noteId]: { [cardIdx]: {stage,due,last} } }
const onlyDue = ref(false)
const handoffInfo = ref('')
const askQuestion = ref('')
const askLoading = ref(false)
const askError = ref('')
const askResult = ref(null)

onMounted(() => {
  history.value = loadJson(HISTORY_KEY, [])
  reviewMap.value = loadJson(REVIEW_KEY, {})
})

function loadJson (key, fallback) {
  try {
    const raw = localStorage.getItem(key)
    return raw ? JSON.parse(raw) : fallback
  } catch (e) {
    return fallback
  }
}

function persistHistory () {
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(history.value))
  } catch (e) {
    // 存储空间不足时丢弃最旧的笔记再试一次；仍失败则只保留在内存，不阻断主流程
    if (history.value.length > 1) {
      history.value = history.value.slice(0, HISTORY_LIMIT - 1)
      try { localStorage.setItem(HISTORY_KEY, JSON.stringify(history.value)) } catch (err) { /* 忽略 */ }
    }
  }
}

function persistReview () {
  try {
    localStorage.setItem(REVIEW_KEY, JSON.stringify(reviewMap.value))
  } catch (e) { /* 复习调度非关键路径，静默 */ }
}

/** 生成成功后入库：同一内容重新生成会产生新的笔记版本（id 不同），保留学习历史 */
function saveToHistory (parsed) {
  const id = `n_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 7)}`
  activeId.value = id
  const record = {
    id,
    title: title.value.trim() || parsed.title || '',
    createdAt: Date.now(),
    text: text.value,
    note: parsed
  }
  history.value = [record, ...history.value].slice(0, HISTORY_LIMIT)
  persistHistory()
  if (!reviewMap.value[id]) {
    reviewMap.value = { ...reviewMap.value, [id]: {} }
    persistReview()
  }
}

function openHistory (h) {
  if (!h || !h.note) return
  activeId.value = h.id
  title.value = h.title || ''
  text.value = h.text || ''
  note.value = h.note
  doneAssignments.value = Array.isArray(h.note.assignments) ? h.note.assignments.map(() => false) : []
  resetAsk()
  try {
    // 回到结果顶部，让用户立刻看到切换生效
    document.querySelector('.sn__result')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (e) { /* 旧浏览器无 smooth 时忽略 */ }
}

function deleteHistory (id) {
  history.value = history.value.filter((h) => h.id !== id)
  const nextReview = { ...reviewMap.value }
  delete nextReview[id]
  reviewMap.value = nextReview
  persistHistory()
  persistReview()
  if (activeId.value === id) clearAll()
}

function formatTime (ts) {
  const d = new Date(ts)
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getMonth() + 1}月${d.getDate()}日 ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

// ---- 间隔复习（轻量 SM 思路，状态全部本地持久化） ----
function scheduleOf (idx) {
  return reviewMap.value[activeId.value]?.[idx] || null
}

function isDue (idx) {
  const s = scheduleOf(idx)
  return !s || s.due <= Date.now()
}

const dueCount = computed(() => {
  const cards = note.value?.reviewCards
  if (!Array.isArray(cards)) return 0
  return cards.reduce((acc, _, i) => acc + (isDue(i) ? 1 : 0), 0)
})

const dueTotal = computed(() => {
  let total = 0
  const now = Date.now()
  for (const id of Object.keys(reviewMap.value)) {
    const sched = reviewMap.value[id] || {}
    // 历史笔记的卡片数无法从 reviewMap 得知，只有做过评分的卡片才有记录；
    // 未安排过的新卡不计入这里（角标只提醒「已排期且到期」的卡片）
    for (const k of Object.keys(sched)) {
      if (sched[k] && sched[k].due <= now) total += 1
    }
  }
  return total
})

const visibleCards = computed(() => {
  const cards = note.value?.reviewCards
  if (!Array.isArray(cards)) return []
  return cards
    .map((card, idx) => ({ card, idx }))
    .filter((item) => !onlyDue.value || isDue(item.idx))
})

function rateCard (idx, grade) {
  const current = scheduleOf(idx)
  let stage = current?.stage ?? -1
  let due
  if (grade === 'again') {
    stage = 0
    due = Date.now() + 10 * 60 * 1000 // 10 分钟后当堂重测
  } else if (grade === 'hard') {
    stage = Math.max(stage, 0)
    due = Date.now() + DAY_MS
  } else {
    stage = Math.min(stage + 1, GOOD_INTERVALS_DAYS.length - 1)
    due = Date.now() + GOOD_INTERVALS_DAYS[stage] * DAY_MS
  }
  const nextForNote = { ...(reviewMap.value[activeId.value] || {}), [idx]: { stage, due, last: Date.now() } }
  reviewMap.value = { ...reviewMap.value, [activeId.value]: nextForNote }
  persistReview()
}

function dueLabel (idx) {
  const s = scheduleOf(idx)
  if (!s) return '未安排'
  if (s.due <= Date.now()) return '待复习'
  return formatDue(s.due)
}

function startOfDay (d) {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime()
}

function formatDue (ts) {
  const now = Date.now()
  if (ts <= now) return '已到期'
  const d = new Date(ts)
  const hhmm = `${d.getHours()}:${String(d.getMinutes()).padStart(2, '0')}`
  // 必须按日历日判断：间隔 24h 的到期时刻在渲染时已过去几毫秒，
  // 用 diff < DAY_MS 会把“明天同一时刻”误判成“今天 HH:mm”。
  const dayDiff = Math.round((startOfDay(d) - startOfDay(new Date(now))) / DAY_MS)
  if (dayDiff === 0) {
    const diff = ts - now
    if (diff < 60 * 60 * 1000) return `${Math.max(1, Math.round(diff / 60000))} 分钟后`
    return `今天 ${hhmm}`
  }
  if (dayDiff === 1) return `明天 ${hhmm}`
  return `${d.getMonth() + 1}/${d.getDate()} 复习`
}

// ---- 转写面板一键转交 ----
watch(() => studyHandoff.nonce, (n) => {
  if (!n) return
  text.value = studyHandoff.text
  if (studyHandoff.title) title.value = studyHandoff.title
  note.value = null
  doneAssignments.value = []
  activeId.value = ''
  onlyDue.value = false
  resetAsk()
  handoffInfo.value = `已从沟通回放转入 ${studyHandoff.text.length} 字转写。可以先补课程名、删掉无关闲聊，再点击「生成课堂笔记」。`
})

// ---- 本课追问（带原文引用核验） ----
function resetAsk () {
  askQuestion.value = ''
  askError.value = ''
  askResult.value = null
  askLoading.value = false
}

async function runAsk () {
  const q = askQuestion.value.trim()
  askError.value = ''
  if (q.length < 2) {
    askError.value = '请先输入你想弄清的问题（至少 2 个字）。'
    return
  }
  if (text.value.trim().length < 20) {
    askError.value = '缺少课堂原文：请先在上方粘贴课堂稿并生成笔记，或从沟通回放转入转写。'
    return
  }
  askLoading.value = true
  askResult.value = null
  try {
    const data = await fetchStudyAsk({ text: text.value, question: q })
    if (!data || !data.resultJson) throw new Error('返回内容为空，请稍后重试')
    askResult.value = JSON.parse(data.resultJson)
  } catch (e) {
    askError.value = (e && e.message) ? e.message : '提问失败，请稍后重试。'
  } finally {
    askLoading.value = false
  }
}

async function generate () {
  error.value = ''
  if (text.value.trim().length < 20) {
    error.value = '请至少粘贴 20 个字的课堂内容，AI 才能整理出有效结构。'
    return
  }
  loading.value = true
  try {
    const data = await fetchStudyNotes({ text: text.value, title: title.value })
    if (!data || !data.resultJson) throw new Error('返回内容为空，请稍后重试')
    const parsed = JSON.parse(data.resultJson)
    note.value = parsed
    doneAssignments.value = Array.isArray(parsed.assignments) ? parsed.assignments.map(() => false) : []
    onlyDue.value = false
    resetAsk()
    saveToHistory(parsed)
  } catch (e) {
    error.value = (e && e.message) ? e.message : '生成失败，请稍后重试，或先保留原文转写。'
  } finally {
    loading.value = false
  }
}

function fillExample () {
  text.value = EXAMPLE_TEXT
  if (!title.value.trim()) title.value = '高等数学 · 导数的应用（示例）'
  error.value = ''
}

function clearAll () {
  text.value = ''
  title.value = ''
  note.value = null
  doneAssignments.value = []
  error.value = ''
  activeId.value = ''
  onlyDue.value = false
  handoffInfo.value = ''
  resetAsk()
}

function speak (content) {
  try {
    speakSmart(content)
  } catch (e) {
    error.value = '当前浏览器不支持语音朗读，可复制后使用系统朗读。'
  }
}

async function copyText (content, key) {
  try {
    await navigator.clipboard.writeText(content)
    copied.value = key || 'md'
    clearTimeout(copyTimer)
    copyTimer = setTimeout(() => { copied.value = '' }, 1600)
  } catch (e) {
    error.value = '复制失败，请手动选择文本复制。'
  }
}

function buildMarkdown () {
  const n = note.value || {}
  const lines = []
  lines.push(`# ${n.title || '课堂学习笔记'}`)
  if (n.summary) lines.push('', `> ${n.summary}`)
  if (Array.isArray(n.outline) && n.outline.length) {
    lines.push('', '## 课堂脉络')
    n.outline.forEach((item, i) => lines.push(`${i + 1}. ${item}`))
  }
  if (Array.isArray(n.keyPoints) && n.keyPoints.length) {
    lines.push('', '## 核心知识点')
    n.keyPoints.forEach((p) => lines.push(`- ${p}`))
  }
  if (Array.isArray(n.assignments) && n.assignments.length) {
    lines.push('', '## 作业 / 考试 / 截止事项')
    n.assignments.forEach((a) => lines.push(`- [ ] ${a.task}${a.due ? `（时间：${a.due}）` : ''}`))
  }
  if (Array.isArray(n.reviewCards) && n.reviewCards.length) {
    lines.push('', '## 复习自测卡')
    n.reviewCards.forEach((c, i) => {
      lines.push(`**Q${i + 1}：${c.q}**`, '', `A：${c.a}`, '')
    })
  }
  if (Array.isArray(n.questions) && n.questions.length) {
    lines.push('', '## 课后值得弄清的问题')
    n.questions.forEach((q) => lines.push(`- ${q}`))
  }
  if (Array.isArray(n.askTeacher) && n.askTeacher.length) {
    lines.push('', '## 发给老师 / 同学的提问话术')
    n.askTeacher.forEach((q) => lines.push(`> ${q}`, ''))
  }
  lines.push('', '---', '由听障辅助系统「课堂学习护航」生成，请结合课件与教师原话核对。')
  return lines.join('\n')
}

function copyMarkdown () {
  return copyText(buildMarkdown(), 'md')
}

function downloadMarkdown () {
  try {
    const blob = new Blob([buildMarkdown()], { type: 'text/markdown;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    const safeName = (note.value.title || '课堂学习笔记').replace(/[\\/:*?"<>|]/g, '_').slice(0, 40)
    a.href = url
    a.download = `${safeName}.md`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch (e) {
    error.value = '导出失败，可使用「复制 Markdown 笔记」后粘贴到文档中。'
  }
}
</script>

<style scoped>
.sn {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 2px 2px 8px;
  color: var(--c-text, #1f2937);
  font-size: 14px;
  line-height: 1.65;
}

.sn__notice {
  padding: 10px 12px;
  border-radius: var(--radius-sm, 10px);
  background: rgba(14, 159, 110, 0.08);
  border: 1px solid rgba(14, 159, 110, 0.25);
  color: #065f46;
  font-size: 13px;
}

.sn__label {
  font-weight: 700;
  font-size: 13px;
  color: var(--c-text, #1f2937);
}

.sn__input,
.sn__textarea {
  width: 100%;
  box-sizing: border-box;
  border: 1px solid var(--c-border, #d7dde5);
  border-radius: var(--radius-sm, 10px);
  padding: 10px 12px;
  font: inherit;
  color: inherit;
  background: var(--c-surface, #fff);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.sn__textarea {
  resize: vertical;
  min-height: 132px;
  line-height: 1.7;
}

.sn__input:focus,
.sn__textarea:focus {
  outline: none;
  border-color: var(--c-accent, #0e9f6e);
  box-shadow: 0 0 0 3px rgba(14, 159, 110, 0.15);
}

.sn__meta {
  display: flex;
  justify-content: flex-end;
  margin-top: -4px;
  font-size: 12px;
  color: var(--c-text-sub, #6b7280);
}

.sn__meta-warn {
  color: #b45309;
  font-weight: 700;
}

.sn__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.sn__btn {
  min-height: 40px;
  padding: 8px 16px;
  border-radius: var(--radius-sm, 10px);
  border: 1px solid var(--c-border, #d7dde5);
  background: var(--c-surface, #fff);
  color: var(--c-text, #1f2937);
  font: inherit;
  font-weight: 600;
  cursor: pointer;
  transition: transform 0.12s ease, background 0.15s ease, border-color 0.15s ease, opacity 0.15s ease;
}

.sn__btn:hover:not(:disabled) {
  border-color: var(--c-accent, #0e9f6e);
  color: #065f46;
}

.sn__btn:active:not(:disabled) {
  transform: translateY(1px);
}

.sn__btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.sn__btn--primary {
  background: var(--c-accent, #0e9f6e);
  border-color: var(--c-accent, #0e9f6e);
  color: #fff;
}

.sn__btn--primary:hover:not(:disabled) {
  background: #0b8a5f;
  border-color: #0b8a5f;
  color: #fff;
}

.sn__btn--ghost {
  background: transparent;
}

.sn__btn--small {
  min-height: 34px;
  padding: 5px 12px;
  font-size: 13px;
}

.sn__hint {
  margin: 0;
  font-size: 12.5px;
  color: var(--c-text-sub, #6b7280);
}

.sn__error {
  margin: 0;
  padding: 9px 12px;
  border-radius: var(--radius-sm, 10px);
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
  font-size: 13px;
}

.sn__banner {
  padding: 9px 12px;
  border-radius: var(--radius-sm, 10px);
  background: #fffbeb;
  border: 1px solid #fde68a;
  color: #92400e;
  font-size: 13px;
}

.sn__result {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 4px;
}

.sn__head-card,
.sn__card {
  border: 1px solid var(--c-border, #e5e7eb);
  border-radius: var(--radius-md, 14px);
  background: var(--c-surface, #fff);
  padding: 12px 14px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.sn__head-card {
  background: linear-gradient(135deg, rgba(14, 159, 110, 0.1), rgba(14, 159, 110, 0.02));
  border-color: rgba(14, 159, 110, 0.28);
}

.sn__note-title {
  margin: 0 0 6px;
  font-size: 17px;
  line-height: 1.45;
  color: #064e3b;
}

.sn__summary {
  margin: 0 0 10px;
  color: var(--c-text, #1f2937);
}

.sn__card-title {
  font-weight: 800;
  font-size: 14px;
  margin-bottom: 8px;
  color: #065f46;
}

.sn__mini-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.sn__outline {
  margin: 0;
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sn__points {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sn__points li {
  display: flex;
  gap: 9px;
  align-items: flex-start;
}

.sn__point-no {
  flex: none;
  width: 22px;
  height: 22px;
  margin-top: 1px;
  border-radius: 50%;
  background: rgba(14, 159, 110, 0.14);
  color: #047857;
  font-size: 12px;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.sn__card--todo {
  border-color: #fcd34d;
  background: #fffdf5;
}

.sn__todos {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sn__todo {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  cursor: pointer;
}

.sn__todo input {
  width: 18px;
  height: 18px;
  margin-top: 3px;
  accent-color: #0e9f6e;
  flex: none;
}

.sn__todo .is-done {
  text-decoration: line-through;
  color: var(--c-text-sub, #9ca3af);
}

.sn__due {
  display: inline-block;
  margin-left: 8px;
  font-style: normal;
  font-size: 12.5px;
  font-weight: 700;
  color: #b45309;
  background: #fef3c7;
  border-radius: 999px;
  padding: 1px 9px;
  white-space: nowrap;
}

.sn__cards {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sn__flash {
  border: 1px solid var(--c-border, #e5e7eb);
  border-radius: var(--radius-sm, 10px);
  background: var(--c-bg-soft, #f9fafb);
  padding: 0;
  overflow: hidden;
}

.sn__flash summary {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  cursor: pointer;
  font-weight: 600;
  list-style: none;
  min-height: 44px;
  box-sizing: border-box;
}

.sn__flash summary::-webkit-details-marker {
  display: none;
}

.sn__flash-q {
  flex: 1;
}

.sn__flash-hint {
  flex: none;
  font-size: 12px;
  font-weight: 600;
  color: #047857;
}

.sn__flash[open] .sn__flash-hint {
  visibility: hidden;
}

.sn__flash-a {
  margin: 0;
  padding: 10px 12px 12px;
  border-top: 1px dashed var(--c-border, #e5e7eb);
  color: #374151;
  background: var(--c-surface, #fff);
}

.sn__list {
  margin: 0;
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sn__card--speak {
  border-color: rgba(14, 159, 110, 0.3);
  background: rgba(14, 159, 110, 0.04);
}

.sn__phrase {
  padding: 9px 0;
  border-top: 1px dashed rgba(14, 159, 110, 0.25);
}

.sn__phrase:first-of-type {
  border-top: none;
  padding-top: 0;
}

.sn__phrase-text {
  margin: 0 0 8px;
  font-weight: 600;
}

/* ---- 转写转交提示 ---- */
.sn__handoff {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: var(--radius-sm, 10px);
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e40af;
  font-size: 13px;
}

.sn__handoff-text {
  flex: 1;
}

.sn__handoff-x {
  flex: none;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: #1e40af;
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
}

.sn__handoff-x:hover {
  background: rgba(30, 64, 175, 0.1);
}

/* ---- 本机笔记库 ---- */
.sn__history {
  border: 1px solid var(--c-border, #e5e7eb);
  border-radius: var(--radius-sm, 10px);
  background: var(--c-surface, #fff);
  padding: 0 12px;
}

.sn__history-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-height: 44px;
  padding: 8px 0;
  font-weight: 700;
  font-size: 13.5px;
  cursor: pointer;
  list-style: none;
}

.sn__history-summary::-webkit-details-marker {
  display: none;
}

.sn__history-due {
  flex: none;
  font-size: 12px;
  font-weight: 800;
  color: #b45309;
  background: #fef3c7;
  border-radius: 999px;
  padding: 2px 10px;
}

.sn__history-list {
  list-style: none;
  margin: 0;
  padding: 4px 0 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sn__history-item {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid var(--c-border, #e5e7eb);
  border-radius: var(--radius-sm, 10px);
  padding: 4px 6px 4px 10px;
}

.sn__history-item.is-active {
  border-color: #0e9f6e;
  background: rgba(14, 159, 110, 0.06);
}

.sn__history-open {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 6px 4px;
  border: 0;
  background: transparent;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.sn__history-title {
  font-weight: 700;
  font-size: 13.5px;
  color: var(--c-text, #1f2937);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}

.sn__history-meta {
  font-size: 12px;
  color: var(--c-text-sub, #6b7280);
}

.sn__history-del {
  flex: none;
  min-height: 34px;
  padding: 4px 12px;
  border: 1px solid #fecaca;
  border-radius: 8px;
  background: #fff;
  color: #b91c1c;
  font: inherit;
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
}

.sn__history-del:hover {
  background: #fef2f2;
}

.sn__history-empty {
  margin: 0;
  padding: 2px 0 12px;
  font-size: 12.5px;
  color: var(--c-text-sub, #6b7280);
}

/* ---- 复习调度条与评分 ---- */
.sn__review-bar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.sn__review-title {
  margin-bottom: 0;
}

.sn__review-tools {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.sn__review-count {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--c-text-sub, #6b7280);
  background: var(--c-surface-sunken, #f3f5f7);
  border-radius: 999px;
  padding: 2px 10px;
}

.sn__review-count.is-due {
  color: #b45309;
  background: #fef3c7;
}

.sn__review-filter {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}

.sn__review-filter input {
  width: 17px;
  height: 17px;
  accent-color: #0e9f6e;
}

.sn__flash-due {
  flex: none;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--c-text-sub, #6b7280);
  background: var(--c-surface-sunken, #eef1f4);
  border-radius: 999px;
  padding: 1px 9px;
  white-space: nowrap;
}

.sn__flash-due.is-due {
  color: #b45309;
  background: #fef3c7;
}

.sn__rate {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px 12px;
  border-top: 1px dashed var(--c-border, #e5e7eb);
  background: var(--c-surface, #fff);
}

.sn__rate-label {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--c-text-sub, #6b7280);
}

.sn__rate-btn {
  min-height: 38px;
  padding: 6px 14px;
  border-radius: 999px;
  border: 1px solid var(--c-border, #d7dde5);
  background: #fff;
  font: inherit;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
  transition: transform 0.12s ease, background 0.15s ease;
}

.sn__rate-btn:active {
  transform: scale(0.96);
}

.sn__rate-btn--bad:hover {
  border-color: #ef4444;
  background: #fef2f2;
  color: #b91c1c;
}

.sn__rate-btn--mid:hover {
  border-color: #f59e0b;
  background: #fffbeb;
  color: #b45309;
}

.sn__rate-btn--good:hover {
  border-color: #0e9f6e;
  background: #ecfdf5;
  color: #047857;
}

.sn__rate-next {
  font-size: 12px;
  color: var(--c-text-sub, #6b7280);
}

.sn__review-done {
  margin: 4px 0 8px;
  padding: 12px;
  text-align: center;
  font-size: 13.5px;
  font-weight: 600;
  color: #047857;
  background: #ecfdf5;
  border: 1px dashed #6ee7b7;
  border-radius: var(--radius-sm, 10px);
}

/* ---- 本课追问 ---- */
.sn__card--ask {
  border-color: rgba(37, 99, 235, 0.28);
  background: linear-gradient(135deg, rgba(37, 99, 235, 0.05), rgba(37, 99, 235, 0.01));
}

.sn__ask-suggest {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.sn__chip {
  max-width: 100%;
  min-height: 36px;
  padding: 6px 13px;
  border-radius: 999px;
  border: 1px solid #bfdbfe;
  background: #fff;
  color: #1d4ed8;
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  text-align: left;
  transition: background 0.15s ease, border-color 0.15s ease;
}

.sn__chip:hover:not(:disabled) {
  background: #eff6ff;
  border-color: #60a5fa;
}

.sn__chip:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.sn__ask-row {
  display: flex;
  gap: 8px;
}

.sn__ask-input {
  flex: 1;
  min-width: 0;
}

.sn__ask-submit {
  flex: none;
}

.sn__answer {
  margin-top: 10px;
  padding: 11px 13px;
  border-radius: var(--radius-sm, 10px);
  background: #fff;
  border: 1px solid #bfdbfe;
}

.sn__answer.is-degraded {
  border-color: #fde68a;
  background: #fffdf5;
}

.sn__answer-text {
  margin: 0 0 8px;
  font-weight: 600;
  white-space: pre-wrap;
}

.sn__quotes-title {
  font-size: 12.5px;
  font-weight: 800;
  color: #1e40af;
  margin-bottom: 6px;
}

.sn__quote {
  margin: 0 0 6px;
  padding: 7px 11px;
  border-left: 3px solid #60a5fa;
  background: #f8fafc;
  border-radius: 0 8px 8px 0;
  font-size: 13px;
  color: #334155;
  line-height: 1.7;
}

.sn__answer-note {
  margin-top: 8px;
  font-size: 12px;
  color: #92400e;
}

@media (max-width: 640px) {
  .sn {
    font-size: 14.5px;
  }

  .sn__actions .sn__btn {
    flex: 1 1 auto;
  }

  .sn__btn--primary {
    flex-basis: 100%;
  }

  .sn__ask-row {
    flex-direction: column;
  }

  .sn__ask-submit {
    width: 100%;
  }

  .sn__review-tools {
    width: 100%;
    justify-content: space-between;
  }

  .sn__rate-btn {
    flex: 1 1 auto;
    padding-inline: 10px;
  }

  .sn__history-item {
    flex-wrap: wrap;
  }
}

@media (prefers-reduced-motion: reduce) {
  .sn__btn,
  .sn__input,
  .sn__textarea {
    transition: none;
  }
}
</style>
