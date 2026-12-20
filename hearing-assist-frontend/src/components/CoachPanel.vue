<template>
  <div class="coach">
    <!-- 触发区：没有会话内容时不给出无意义的按钮 -->
    <div class="coach__bar">
      <p class="coach__lead">
        看这次沟通还缺什么、哪些数字要再核一遍。
        <span class="coach__lead-sub">基于本次会话的全部记录，不臆测未说出口的内容。</span>
      </p>
      <button class="coach__go" type="button" :disabled="!canAsk || busy" @click="ask">
        <svg v-if="busy" class="coach__spin" viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="12" cy="12" r="8" fill="none" stroke="currentColor" stroke-width="2" stroke-dasharray="36 12" />
        </svg>
        {{ busy ? '分析中' : result ? '重新分析' : '给我建议' }}
      </button>
    </div>

    <p v-if="error" class="coach__error" role="alert">{{ error }}</p>

    <template v-if="result">
      <!-- 建议追问：唯一带「说这句」的一组，是教练的核心产出 -->
      <section v-if="clarify.length" class="blk blk--act">
        <h3 class="blk__label">你可以这样追问</h3>
        <ul class="blk__list">
          <li v-for="(item, i) in clarify" :key="`c-${i}`" class="blk__item blk__item--act">
            <p class="blk__text">{{ item }}</p>
            <div class="blk__acts">
              <button class="act" type="button" @click="speak(item, `c-${i}`)">
                {{ speakingKey === `c-${i}` ? '停止' : '朗读' }}
              </button>
              <button class="act act--primary" type="button" @click="$emit('adopt', item)">说这句</button>
            </div>
          </li>
        </ul>
      </section>

      <!-- 需要核对：听障用户最该盯的一组，用朱砂竖条标记 -->
      <section v-if="risk.length" class="blk blk--risk">
        <h3 class="blk__label">请再核对一遍</h3>
        <ul class="blk__list">
          <li v-for="(item, i) in risk" :key="`r-${i}`" class="blk__item blk__item--risk">
            {{ item }}
          </li>
        </ul>
      </section>

      <!-- 待落实：对方提到但还没闭环的事 -->
      <section v-if="missed.length" class="blk blk--todo">
        <h3 class="blk__label">还没落实的事</h3>
        <ul class="blk__list">
          <li v-for="(item, i) in missed" :key="`m-${i}`" class="blk__item">{{ item }}</li>
        </ul>
      </section>

      <!-- 改进策略：给下一次沟通用 -->
      <section v-if="strategy.length" class="blk blk--strategy">
        <h3 class="blk__label">下次可以这样</h3>
        <ul class="blk__list">
          <li v-for="(item, i) in strategy" :key="`s-${i}`" class="blk__item blk__item--strategy">
            {{ item }}
          </li>
        </ul>
      </section>

      <p v-if="!clarify.length && !risk.length && !missed.length && !strategy.length" class="coach__none">
        这次沟通没有发现明显遗漏。
      </p>
    </template>

    <!-- 空态：不是一句干巴巴的「先录一轮」，
         而是把「这里将来会给你什么」说清楚——
         用户知道能得到什么，才愿意先录那第一轮。 -->
    <div v-else-if="!canAsk" class="coach__empty">
      <span class="coach__empty-ico" aria-hidden="true">
        <svg viewBox="0 0 24 24">
          <path d="M4.5 6.2A2.2 2.2 0 0 1 6.7 4h10.6a2.2 2.2 0 0 1 2.2 2.2v7.1a2.2 2.2 0 0 1-2.2 2.2H10l-3.8 3.6v-3.6h-1.7a1.1 1.1 0 0 1-1.1-1.1Z" />
          <path d="M8.6 8.6h6.8" />
          <path d="M8.6 11.6h4.2" />
        </svg>
      </span>
      <p class="coach__empty-title">先录一轮，再来问该追问什么</p>
      <p class="coach__empty-hint">
        没有内容时给不出有依据的建议。录完一轮后，这里会告诉你三件事。
      </p>

      <ul class="coach__empty-list">
        <li class="coach__empty-item">
          <span class="coach__empty-dot" aria-hidden="true" />
          <span><strong>该追问什么</strong>——对方没说清、但你需要知道的问题</span>
        </li>
        <li class="coach__empty-item">
          <span class="coach__empty-dot" aria-hidden="true" />
          <span><strong>哪些数字要再核</strong>——时间、金额、剂量这类说错了代价大的信息</span>
        </li>
        <li class="coach__empty-item">
          <span class="coach__empty-dot" aria-hidden="true" />
          <span><strong>什么还没落实</strong>——对方提到但这次没说清怎么做的事</span>
        </li>
      </ul>
      <p class="coach__empty-foot">所有建议都只基于本次会话的原话，不臆测对方未说出口的内容。</p>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { fetchCoach } from '../api/extension.js'
import { speakSmart, speechState, stopSpeaking } from '../utils/speech.js'
import { toUserMessage } from '../utils/safeMessage.js'

const props = defineProps({
  /** 当前会话 ID，没有会话时为空 */
  conversationId: { type: [Number, String], default: null },
  /** 当前沟通场景 */
  scene: { type: String, default: 'daily' },
  /** 本次会话的轮次数，用于判断能否给出建议 */
  turnCount: { type: Number, default: 0 }
})

const emit = defineEmits(['adopt', 'missed', 'result'])

const busy = ref(false)
const error = ref('')
const raw = ref('')
const speakingKey = ref('')

const canAsk = computed(() => Boolean(props.conversationId) && props.turnCount > 0)

/** 解析后端返回的教练 JSON；解析失败视为无结果 */
const parsed = computed(() => {
  if (!raw.value) return null
  try {
    return JSON.parse(raw.value)
  } catch (e) {
    return null
  }
})

const result = computed(() => parsed.value)
const clarify = computed(() => toList(parsed.value && parsed.value.clarify))
const missed = computed(() => toList(parsed.value && parsed.value.missed))
const strategy = computed(() => toList(parsed.value && parsed.value.strategy))
const risk = computed(() => toList(parsed.value && parsed.value.risk))

function toList (value) {
  if (!Array.isArray(value)) return []
  return value.filter((x) => typeof x === 'string' && x.trim()).map((x) => x.trim())
}

// 待落实事项要同步到「核对清单」标签页，两处共用同一份数据
watch(missed, (value) => {
  emit('missed', value)
}, { immediate: true })

// 完整建议要上抛给父级，导出沟通档案时一并写入
watch(result, (value) => {
  emit('result', value)
}, { immediate: true })

/** 向后端请求教练建议 */
async function ask () {
  if (!canAsk.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    const data = await fetchCoach(props.conversationId, props.scene)
    raw.value = (data && data.coachJson) || ''
    if (!parsed.value) error.value = '建议内容解析失败，请重试。'
  } catch (e) {
    error.value = toUserMessage(e.message, '获取建议失败，请稍后重试。')
  } finally {
    busy.value = false
  }
}

/** 朗读建议 */
function speak (text, key) {
  if (speakingKey.value === key && speechState.speaking) {
    stopSpeaking()
    speakingKey.value = ''
    return
  }
  speakingKey.value = key
  speakSmart(text, { voice: 'female', speed: 'normal', source: 'coach' })
}
</script>

<style scoped>
.coach {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.coach__bar {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--c-border);
}

.coach__lead {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.6;
  color: var(--c-text);
}

/* 教练空态：图 + 标题 + 三条「将来给你什么」+ 一句边界说明。
   填充原本大片留白的同时，也让用户明白这个板块的用途。 */
.coach__empty {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
  padding: 18px 20px;
  background-color: var(--c-tertiary-soft);
  border: 1px solid var(--t-plum-border);
  border-radius: var(--radius);
}

.coach__empty-ico {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  color: var(--c-tertiary);
  background-color: var(--c-surface);
  border-radius: 50%;

  svg {
    width: 23px;
    height: 23px;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.7;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
}

.coach__empty-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--fs-h3);
  font-weight: 600;
  color: var(--c-text);
}

.coach__empty-hint {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.65;
  color: var(--c-text-sub);
  text-wrap: pretty;
}

.coach__empty-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 4px 0 0;
  padding: 0;
  list-style: none;
}

.coach__empty-item {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  font-size: var(--fs-body);
  line-height: 1.6;
  color: var(--c-text);

  strong {
    font-weight: 700;
    color: var(--c-tertiary-text);
  }
}

.coach__empty-dot {
  flex: none;
  width: 6px;
  height: 6px;
  margin-top: 0.62em;
  background-color: var(--c-tertiary);
  border-radius: 50%;
}

.coach__empty-foot {
  margin: 2px 0 0;
  padding-top: 9px;
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
  border-top: 1px solid var(--t-plum-border);
}

.coach__lead-sub {
  display: block;
  margin-top: 3px;
  font-size: var(--fs-small);
  color: var(--c-text-sub);
}

.coach__go {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 38px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 700;
  color: var(--c-text);
  background-color: transparent;
  border: 1px solid var(--c-text);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.coach__go:hover:not(:disabled) {
  color: #ffffff;
  background-color: var(--c-text);
}

.coach__go:disabled {
  color: var(--c-text-sub);
  border-color: var(--c-border-strong);
  cursor: not-allowed;
}

.coach__spin {
  width: 15px;
  height: 15px;
  animation: coach-spin 0.9s linear infinite;
}

@keyframes coach-spin {
  to { transform: rotate(360deg); }
}

@media (prefers-reduced-motion: reduce) {
  .coach__spin { animation: none; }
}

.coach__error {
  margin: 0;
  padding: 8px 12px;
  font-size: var(--fs-small);
  color: var(--c-danger);
  background-color: var(--c-danger-soft);
  border-radius: var(--radius-sm);
}

.coach__none {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.7;
  color: var(--c-text-sub);
}

.blk {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding: 14px 16px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
}

.blk__label {
  margin: 0;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--c-border);
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--c-text);
}

.blk__list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.blk__item {
  padding: 9px 0 9px 14px;
  border-left: 2px solid var(--c-border);
  font-size: var(--fs-body);
  line-height: 1.6;
  color: var(--c-text);
}

/* 三组建议是三种不同的紧迫度，各自给一块可辨认的底：
     · 「请再核对一遍」= 风险，红（最该盯的数字）
     · 「你可以这样追问」= 可执行，蓝（能直接用的动作）
     · 「还没落实的事」= 待办，橙（要做但还没做）
   颜色之外还有各自的左侧竖条，色弱模式也能靠形状区分。 */
.blk--risk {
  background-color: var(--c-danger-soft);
  border-color: #f5c6c6;

  .blk__label {
    color: var(--c-danger);
    border-bottom-color: #f0b4b4;
  }
}

.blk--act {
  background-color: var(--c-primary-soft);
  border-color: var(--t-blue-border);

  .blk__label {
    color: var(--c-primary-dark);
    border-bottom-color: #c2d8ff;
  }
}

.blk--todo {
  background-color: var(--c-quartary-soft);
  border-color: var(--t-apricot-border);

  .blk__label {
    color: var(--c-quartary-text);
    border-bottom-color: #ffd9a0;
  }
}

/* 「下次可以这样」= 方法建议，与会话产物的紫色体系一致 */
.blk--strategy {
  background-color: var(--c-tertiary-soft);
  border-color: var(--t-plum-border);

  .blk__label {
    color: var(--c-tertiary-text);
    border-bottom-color: #d9c9ff;
  }
}

/* 风险项用红色竖条——听障用户最该盯的就是这些数字。 */
.blk__item--risk {
  border-left-color: var(--c-danger-mark);
}

/* 可执行的一组给足操作空间 */
.blk__item--act {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding-left: 0;
  border-left: 0;
  padding-bottom: 14px;
  margin-bottom: 14px;
  border-bottom: 1px solid var(--c-border);
}

.blk__item--act:last-child {
  padding-bottom: 0;
  margin-bottom: 0;
  border-bottom: 0;
}

.blk__item--act .blk__text {
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--fs-large);
  line-height: 1.55;
  color: var(--c-text);
}

.blk__acts {
  display: flex;
  gap: 8px;
}

.act {
  min-height: 34px;
  padding: 0 13px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease;
}

.act:hover {
  color: var(--c-text);
  border-color: var(--c-text-sub);
}

.act--primary {
  color: var(--c-accent);
  border-color: var(--c-accent);
}

.act--primary:hover {
  color: #ffffff;
  background-color: var(--c-accent);
}
</style>
