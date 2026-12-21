<template>
  <section class="talk" aria-labelledby="talk-title">
    <h2 id="talk-title" class="panel-title panel-title--talk">
      <span class="step step--talk" aria-hidden="true">
        <svg viewBox="0 0 24 24">
          <path d="M4 8.5h13" />
          <path d="M14.2 5.2 17.5 8.5 14.2 11.8" />
          <path d="M20 15.5H7" />
          <path d="M9.8 12.2 6.5 15.5 9.8 18.8" />
        </svg>
      </span>
      我说给对方听
    </h2>

    <p class="talk__lead">
      打字或选一句常用语，点「朗读」让设备把话大声说出来。朗读不需要麦克风；开启 AI 预测后，输入内容会经本系统后端调用智谱 GLM 生成候选。
    </p>

    <label class="field">
      <span class="field__label">要说的话</span>
      <textarea
        ref="inputEl"
        v-model="text"
        class="talk__input"
        rows="3"
        placeholder="例如：你好，我听力不好，请说慢一点，或者写下来给我看。"
        aria-describedby="talk-tip"
        @keydown="onInputKeydown"
      ></textarea>
    </label>

    <div class="talk__ai">
      <label class="talk__ai-switch">
        <input
          v-model="aiPredict"
          type="checkbox"
          aria-describedby="talk-ai-hint"
        />
        <span>智谱 AI 智能预测</span>
      </label>
      <p id="talk-ai-hint" class="talk__ai-hint">
        输入至少 2 个字并稍作停顿，会自动推荐句子；带<b>「智能」</b>标签的是智谱 GLM 云端候选，其余是本机常用句式。
      </p>
    </div>

    <!-- 表达预测：打两个字就猜你接下来要说什么，↑↓ 选择、回车填入 -->
    <div v-if="candidates.length" class="suggest" role="group" aria-label="表达预测候选">
      <div class="suggest__head">
        <span class="suggest__title">猜你要说</span>
        <span v-if="suggestLoading" class="suggest__state">正在想…</span>
        <span v-else class="suggest__hint">↑↓ 选择，回车填入</span>
      </div>
      <ul class="suggest__list">
        <li v-for="(c, i) in candidates" :key="c.text">
          <button
            class="suggest__item"
            :class="{ 'suggest__item--active': i === activeIndex }"
            type="button"
            :aria-pressed="i === activeIndex"
            @click="adopt(c)"
          >
            <span class="suggest__text">{{ c.text }}</span>
            <span v-if="c.source === 'model'" class="suggest__tag">智能</span>
          </button>
        </li>
      </ul>
    </div>

    <div class="talk__rates" role="group" aria-label="朗读语速">
      <span class="talk__rates-label">语速</span>
      <div class="seg seg--compact">
        <button
          v-for="r in SPEECH_RATES"
          :key="r.key"
          class="seg__item"
          :class="{ 'seg__item--active': rateKey === r.key }"
          type="button"
          :aria-pressed="rateKey === r.key"
          @click="rateKey = r.key"
        >
          {{ r.label }}
        </button>
      </div>
    </div>

    <div class="talk__rates" role="group" aria-label="朗读音色">
      <span class="talk__rates-label">音色</span>
      <div class="seg seg--compact">
        <button
          v-for="v in VOICES"
          :key="v.key"
          class="seg__item"
          :class="{ 'seg__item--active': voice === v.key }"
          type="button"
          :aria-pressed="voice === v.key"
          @click="voice = v.key"
        >
          {{ v.label }}
        </button>
      </div>
    </div>

    <button
      class="btn btn--talk"
      type="button"
      :disabled="!canSpeak"
      @click="toggleSpeak"
    >
      <svg v-if="isMine" class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
        <rect x="6.5" y="6.5" width="11" height="11" rx="2.5" />
      </svg>
      <svg v-else class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M4 9.4h3.2L11.4 6v12L7.2 14.6H4z" />
        <path d="M15.4 9.3a4 4 0 0 1 0 5.4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
        <path d="M18.1 6.7a7.6 7.6 0 0 1 0 10.6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
      </svg>
      {{ isMine ? '停止朗读' : '朗读给对方听' }}
    </button>

    <p v-if="!speechState.supported" class="talk__warn" role="status">
      当前浏览器不支持原生语音朗读，系统会自动改用服务端合成，请保持联网。
    </p>

    <div class="talk__phrases">
      <div class="talk__tabs" role="group" aria-label="常用语场景分类">
        <button
          v-for="g in PHRASE_GROUPS"
          :key="g.key"
          class="tab"
          :class="{ 'tab--active': groupKey === g.key }"
          type="button"
          :aria-pressed="groupKey === g.key"
          @click="groupKey = g.key"
        >
          {{ g.label }}
        </button>
      </div>

      <ul class="talk__chips">
        <li v-for="(p, i) in activeGroup.phrases" :key="`${activeGroup.key}-${i}`">
          <button class="chip-btn" type="button" @click="sayIt(p)">
            <span class="chip-btn__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M4 9.4h3.2L11.4 6v12L7.2 14.6H4z" />
                <path d="M15.4 9.3a4 4 0 0 1 0 5.4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
              </svg>
            </span>
            <span class="chip-btn__text">{{ p }}</span>
          </button>
        </li>
      </ul>

      <p id="talk-tip" class="talk__tip">点一下常用语会立刻朗读，并填进上方输入框，可再修改。</p>
    </div>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PHRASE_GROUPS, suggestLocal } from '../data/phrases.js'
import { fetchSuggest, sendSuggestFeedback } from '../api/extension.js'
import { SPEECH_RATES, speakSmart, speechState, stopSpeaking } from '../utils/speech.js'

const props = defineProps({
  /** 要朗读的文字（由父组件持有，便于「采用回复建议」写入） */
  draft: { type: String, default: '' },
  /** 当前场景 key，用于给候选排序 */
  scene: { type: String, default: 'daily' },
  /** 当前会话最近几轮的核心诉求（L2 上文候选） */
  recentPoints: { type: Array, default: () => [] },
  /** 当前会话 ID，可为空 */
  conversationId: { type: [Number, String], default: null }
})

const emit = defineEmits(['update:draft'])

/** 输入框双向绑定（回写到父组件的 draft） */
const text = computed({
  get: () => props.draft,
  set: (v) => emit('update:draft', v)
})

const inputEl = ref('')
/** 语速档位 key：slow | normal | fast */
const rateKey = ref('normal')
/** 音色（M6）：female | male | xiaomei | xiaoyu */
const voice = ref('female')
/** 当前常用语分类 key */
const groupKey = ref(PHRASE_GROUPS[0].key)

const VOICES = [
  { key: 'female', label: '女声' },
  { key: 'male', label: '男声' }
]

const rate = computed(() => (SPEECH_RATES.find((r) => r.key === rateKey.value) || SPEECH_RATES[1]).rate)
const activeGroup = computed(
  () => PHRASE_GROUPS.find((g) => g.key === groupKey.value) || PHRASE_GROUPS[0]
)

const canSpeak = computed(() => text.value.trim() !== '')
/** 当前正在朗读的确实是本面板发起的（避免与「回复建议」的朗读状态串台） */
const isMine = computed(() => speechState.speaking && speechState.source === 'talkback')

/** 朗读 / 停止 */
function toggleSpeak () {
  if (isMine.value) {
    stopSpeaking()
    return
  }
  // M6：优先后端 TTS 保证 iOS / 微信内置浏览器可播放，失败回退浏览器原生
  speakSmart(text.value, { voice: voice.value, speed: rateKey.value, browserRate: rate.value, source: 'talkback' })
}

/** 点常用语：填入输入框并立刻朗读 */
function sayIt (phrase) {
  emit('update:draft', phrase)
  speakSmart(phrase, { voice: voice.value, speed: rateKey.value, browserRate: rate.value, source: 'talkback' })
}

// ==================== 表达预测（F1） ====================

/** 候选句列表：本地候选先出，服务端候选后到后合并不重排 */
const candidates = ref([])
/** 键盘高亮的候选下标，-1 表示无 */
const activeIndex = ref(-1)
const suggestLoading = ref(false)
/** 智谱 GLM 云端预测开关；关闭后只保留零延迟本地句式 */
const AI_PREDICT_KEY = 'ha_ai_predict_v1'
const aiPredict = ref(readAiPredictPref())
/** 采用候选后跳过一轮刷新，否则「猜自己猜的话」会无限循环 */
let skipNext = false
let debounceTimer = null
/** 请求序号：只认最后一次请求的返回，避免慢响应覆盖新输入 */
let requestSeq = 0
/** 同一句话只向后端要一次；后端另有 5 分钟缓存 */
const remoteCache = new Map()
/** 产生当前这批候选的输入，反馈上报时要带上它 */
let lastInput = ''
/** 已上报过的「动作|输入|候选」，避免同一句话反复写日志 */
const reportedKeys = new Set()

function readAiPredictPref () {
  try {
    return localStorage.getItem(AI_PREDICT_KEY) !== 'off'
  } catch (e) {
    return true
  }
}

/**
 * 上报采用/忽略。失败静默：个性化排序是「下次更准」，
 * 不能因为它影响本次输入与朗读。
 */
function reportFeedback (candidate, action) {
  const input = lastInput
  if (!input || !candidate) return
  const key = `${action}|${input}|${candidate}`
  if (reportedKeys.has(key)) return
  reportedKeys.add(key)
  sendSuggestFeedback({ text: input, candidate, action, scene: props.scene }).catch(() => {})
}

/**
 * 输入变化时刷新候选。
 *
 * 本地句式同步出（不等待、断网可用），400ms 停顿后才去问服务端，
 * 这样连续打字不会把每个中间状态都发出去消耗额度。
 */
function refreshSuggestions (val) {
  const input = String(val || '').trim()
  clearTimeout(debounceTimer)
  if (skipNext) {
    skipNext = false
    candidates.value = []
    activeIndex.value = -1
    return
  }
  if (input.length < 1) {
    requestSeq++
    // 刚才看过候选却又把输入清空：按「忽略」记一条，帮下一次排得更准
    if (lastInput && candidates.value.length) reportFeedback(candidates.value[0].text, 'ignore')
    lastInput = ''
    candidates.value = []
    activeIndex.value = -1
    suggestLoading.value = false
    return
  }
  lastInput = input
  candidates.value = suggestLocal(input, props.scene, props.recentPoints)
  activeIndex.value = candidates.value.length ? 0 : -1
  // 只打了一个字时先不打扰服务端：中文单字歧义太大，等第二个字或停顿时再问
  if (input.length >= 2 && aiPredict.value) debounceTimer = setTimeout(() => loadRemote(input), 400)
}

/** 请求服务端候选（上文 + 模型），失败静默——本地候选已经够用 */
async function loadRemote (input) {
  const key = `${props.scene}|${input}`
  if (remoteCache.has(key)) {
    mergeCandidates(remoteCache.get(key))
    return
  }
  const seq = ++requestSeq
  suggestLoading.value = true
  try {
    const data = await fetchSuggest(input, props.scene, props.conversationId)
    if (seq !== requestSeq) return
    const list = Array.isArray(data && data.candidates) ? data.candidates : []
    remoteCache.set(key, list)
    mergeCandidates(list)
  } catch (e) {
    // 断网或超时：保留本地候选，无需打扰用户
  } finally {
    if (seq === requestSeq) suggestLoading.value = false
  }
}

/**
 * 合并服务端候选。
 * 前两条本地候选先稳住即时反馈；云端「智能」候选插到第二屏优先级，
 * 避免本地意图句占满 5 条后 GLM 候选永远沉底、用户误以为功能不存在。
 */
function mergeCandidates (list) {
  const current = candidates.value.slice()
  const seen = new Set(current.map((c) => c.text))
  const remoteModel = []
  const remoteOther = []
  for (const c of list) {
    const t = String((c && c.text) || '').trim()
    if (!t || seen.has(t)) continue
    seen.add(t)
    const item = { text: t, source: (c && c.source) || 'model', score: Number(c && c.score) || 0 }
    if (item.source === 'model') remoteModel.push(item)
    else remoteOther.push(item)
  }
  const pinned = current.slice(0, 2)
  const trailing = current.slice(2)
  const merged = [...pinned, ...remoteModel, ...remoteOther, ...trailing].slice(0, 5)
  candidates.value = merged
  if (activeIndex.value < 0 && merged.length) activeIndex.value = 0
}

/** 采用候选：填入并立刻朗读 */
function adopt (c) {
  if (!c || !c.text) return
  skipNext = true
  clearTimeout(debounceTimer)
  reportFeedback(c.text, 'adopt')
  candidates.value = []
  activeIndex.value = -1
  emit('update:draft', c.text)
  speakSmart(c.text, { voice: voice.value, speed: rateKey.value, browserRate: rate.value, source: 'talkback' })
}

/** 输入框键盘操作：↑↓ 选择、回车填入、Esc 收起；输入法选词时不拦截回车 */
function onInputKeydown (e) {
  const n = candidates.value.length
  if (!n) return
  if (e.key === 'ArrowDown') {
    e.preventDefault()
    activeIndex.value = (activeIndex.value + 1) % n
  } else if (e.key === 'ArrowUp') {
    e.preventDefault()
    activeIndex.value = (activeIndex.value - 1 + n) % n
  } else if (e.key === 'Enter' && !e.shiftKey && !e.isComposing && activeIndex.value >= 0) {
    e.preventDefault()
    adopt(candidates.value[activeIndex.value])
  } else if (e.key === 'Escape') {
    if (candidates.value.length) reportFeedback(candidates.value[0].text, 'ignore')
    candidates.value = []
    activeIndex.value = -1
  }
}

watch(text, (val) => refreshSuggestions(val))
watch(() => props.scene, () => refreshSuggestions(text.value))
watch(aiPredict, (enabled) => {
  try {
    localStorage.setItem(AI_PREDICT_KEY, enabled ? 'on' : 'off')
  } catch (e) { /* 隐私模式等场景忽略持久化失败 */ }
  clearTimeout(debounceTimer)
  requestSeq++
  suggestLoading.value = false
  refreshSuggestions(text.value)
})
onBeforeUnmount(() => clearTimeout(debounceTimer))

/** 供父组件在「采用回复建议」后聚焦并滚动到此处 */
function focusInput () {
  const el = inputEl.value
  if (!el) return
  el.scrollIntoView({ behavior: 'smooth', block: 'center' })
  el.focus()
}

defineExpose({ focusInput })
</script>

<style scoped lang="scss">
/* 「我说给对方听」面板。
   顶部绿色标识条由外层 App.vue 的 .zone--talk 统一提供，
   这里不再重复画一条，避免两道色条叠在一起。 */
.talk {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* 语义色：本面板代表「我 → 对方」，用绿区别于「对方说」的蓝。
   实心绿底 + 白色图标 —— 形状（双向箭头）本身就能表意，
   不依赖颜色单独承载信息，大字屏与色弱模式同样可辨。 */
.panel-title .step--talk {
  color: #ffffff;
  background-color: var(--c-accent);
  border-color: var(--c-accent);

  svg {
    width: 20px;
    height: 20px;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.8;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
}

.talk__lead {
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
}

.talk__ai {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
  background-color: rgba(14, 159, 110, 0.06);
  border: 1px solid rgba(14, 159, 110, 0.22);
  border-radius: var(--radius-sm);
}

.talk__ai-switch {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  min-height: 32px;
  font-size: var(--fs-small);
  font-weight: 700;
  color: var(--c-accent-text);
  cursor: pointer;

  input {
    width: 18px;
    height: 18px;
    flex: none;
    accent-color: var(--c-accent-text);
  }
}

.talk__ai-hint {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--c-text-sub);

  b {
    color: var(--c-accent-text);
  }
}

.talk__input {
  width: 100%;
  min-height: 92px;
  padding: 13px 15px;
  font-family: var(--font-display);
  font-size: var(--fs-large);
  font-weight: 500;
  line-height: 1.6;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  resize: vertical;
  transition: border-color var(--dur) var(--ease), box-shadow var(--dur) var(--ease);

  &::placeholder {
    font-weight: 400;
    font-family: var(--font-sans);
    color: #8d959f;
  }

  /* 聚焦用绿色描边：这一块是「我说给对方听」，语义色与分区一致 */
  &:focus {
    border-color: var(--c-accent-text);
    box-shadow: 0 0 0 3px rgba(14, 159, 110, 0.18);
    outline: none;
  }
}

.talk__rates {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.talk__rates-label {
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-text-sub);
}

/* 三个语速档位在窄栏内更紧凑 */
.seg--compact .seg__item {
  min-height: 44px;
  padding: 0 14px;
  font-size: 16px;
}

.btn.btn--talk {
  width: 100%;
  background-color: var(--c-accent);
  border-color: var(--c-accent);
}

/* 两个 class 的特异性高于全局 .btn:disabled，
   禁用态要在这里单独压一次，否则靛青按钮会保持满色。 */
.btn.btn--talk:disabled {
  color: var(--c-text-sub);
  background-color: var(--c-surface-sunken);
  border-color: var(--c-border);
}

.btn.btn--talk:hover:not(:disabled) {
  background-color: var(--c-accent);
  filter: brightness(1.12);
}

.btn-ico {
  width: 22px;
  height: 22px;
  flex: none;
  fill: currentColor;
}

.talk__warn {
  padding: 12px 16px;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-warn);
  background-color: var(--c-warn-soft);
  border: 1px solid rgba(138, 100, 20, 0.35);
  border-radius: var(--radius-sm);
}

/* ---------- 表达预测候选 ---------- */
/* 候选条放在输入框正下方：用户视线还没离开刚才打字的区域，
   不需要往下找，抬手就能点。 */
.suggest {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-sm);
}

.suggest__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.suggest__title {
  font-size: var(--fs-small);
  font-weight: 700;
  color: var(--c-accent-text);
}

.suggest__state,
.suggest__hint {
  font-size: 13px;
  color: var(--c-text-sub);
}

.suggest__list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.suggest__item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-height: 44px;
  padding: 9px 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 500;
  line-height: 1.5;
  text-align: left;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease;

  &:hover {
    color: var(--c-accent-text);
    border-color: var(--c-accent-text);
  }

  &--active {
    color: var(--c-accent-text);
    border-color: var(--c-accent-text);
    background-color: rgba(14, 159, 110, 0.08);
  }
}

.suggest__text {
  flex: 1;
  min-width: 0;
}

/* 「智能」标记：让用户知道这句是模型给的，而不是他刚才写的 */
.suggest__tag {
  flex: none;
  padding: 1px 7px;
  font-size: 11px;
  font-weight: 700;
  color: var(--c-accent-text);
  border: 1px solid currentColor;
  border-radius: 999px;
}

/* ---------- 常用语 ---------- */
.talk__phrases {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--c-border);
}

.talk__tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tab {
  min-height: 40px;
  padding: 0 14px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease, border-color 0.15s ease;

  &:hover {
    color: var(--c-accent);
    border-color: var(--c-accent);
  }

  &--active {
    /* 用深绿底而非亮绿：#0e9f6e 底上的白字只有 3.39:1（AA 不达标），
       #0a7d55 底上的白字 4.9:1，达到 AA。 */
    color: #ffffff;
    background-color: var(--c-accent-text);
    border-color: var(--c-accent-text);
  }

  &--active:hover {
    color: #ffffff;
  }
}

.talk__chips {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

/* ============================================================
   常用语条目：编辑式条目行，不用白卡片
   悬停时向右滑动 + 靛青竖线，提示可点击朗读
   ============================================================ */
.chip-btn {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  padding: 11px 10px 11px 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 500;
  line-height: 1.6;
  text-align: left;
  color: var(--c-text);
  background-color: transparent;
  border: 0;
  border-bottom: 1px solid var(--c-border);
  border-radius: 0;
  cursor: pointer;
  transition: color 0.16s var(--ease), transform 0.16s var(--ease-out),
    background-color 0.16s var(--ease);

  &:hover {
    color: var(--c-accent);
    background-color: rgba(255, 253, 249, 0.75);
    transform: translateX(3px);
  }

  /* 悬停时左侧浮出一条靛青竖线 */
  &::before {
    content: '';
    position: absolute;
    left: 0;
    top: 50%;
    width: 2px;
    height: 0;
    background-color: var(--c-accent);
    transition: height 0.18s var(--ease-out), top 0.18s var(--ease-out);
  }

  &:hover::before {
    top: 18%;
    height: 64%;
  }

  /* 喇叭图标：默认淡墨，悬停才转靛青。
     每行都亮一个蓝喇叭会变成重复色点，反而抢正文。 */
  &__ico {
    flex: 0 0 auto;
    width: 16px;
    height: 16px;
    margin-top: 3px;
    color: var(--c-text-sub);
    fill: currentColor;
    opacity: 0.55;
    transition: color 0.16s var(--ease), opacity 0.16s var(--ease);

    svg {
      display: block;
      width: 100%;
      height: 100%;
    }
  }

  &:hover &__ico {
    color: var(--c-accent);
    opacity: 1;
  }

  &__text {
    flex: 1 1 auto;
  }
}

.talk__tip {
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-text-sub);
}
</style>
