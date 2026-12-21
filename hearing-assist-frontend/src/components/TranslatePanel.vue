<template>
  <div class="tr">
    <p class="tr__intro">
      面对外国友人或外语单据时，把对方的话译成中文并朗读；也可以把你想说的中文译成外语，直接放给对方听。
    </p>

    <!-- 方向切换：外语 → 中文（听对方） / 中文 → 外语（说给对方） -->
    <div class="seg tr__dir" role="group" aria-label="翻译方向">
      <button
        type="button"
        class="seg__item"
        :class="{ 'seg__item--active': direction === 'in' }"
        :aria-pressed="direction === 'in'"
        @click="direction = 'in'"
      >
        外语译成中文
      </button>
      <button
        type="button"
        class="seg__item"
        :class="{ 'seg__item--active': direction === 'out' }"
        :aria-pressed="direction === 'out'"
        @click="direction = 'out'"
      >
        中文译成外语
      </button>
    </div>

    <!-- 语言选择：in 时选择对方语言（含自动检测），out 时选择要说成的语言 -->
    <div class="tr__langs" role="group" :aria-label="direction === 'in' ? '对方语言' : '目标语言'">
      <button
        v-if="direction === 'in'"
        type="button"
        class="tr__lang"
        :class="{ 'tr__lang--on': sourceLang === 'auto' }"
        :aria-pressed="sourceLang === 'auto'"
        @click="sourceLang = 'auto'"
      >
        自动检测
      </button>
      <button
        v-for="l in LANGS"
        :key="l.code"
        type="button"
        class="tr__lang"
        :class="{ 'tr__lang--on': activeLang === l.code }"
        :aria-pressed="activeLang === l.code"
        @click="pickLang(l.code)"
      >
        {{ l.label }}
      </button>
    </div>

    <label class="tr__field">
      <span class="tr__field-label">{{ direction === 'in' ? '对方说的话 / 外语原文' : '你想说的中文' }}</span>
      <textarea
        v-model="text"
        class="tr__textarea"
        rows="4"
        maxlength="2000"
        :placeholder="direction === 'in'
          ? '可直接输入或粘贴外语文字，也可点下方「带入最近转写」'
          : '输入一句简短中文，例如：请问地铁站怎么走？'"
      ></textarea>
      <span class="tr__count">{{ text.length }}/2000</span>
    </label>

    <div class="tr__tools">
      <button v-if="sourceText" type="button" class="tr__link" @click="bringTranscript">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M4 12a8 8 0 0 1 13.7-5.6L20 8.5M20 4v4.5h-4.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
          <path d="M20 12a8 8 0 0 1-13.7 5.6L4 15.5M4 20v-4.5h4.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        带入最近转写
      </button>
      <button type="button" class="tr__link" @click="clearText" :disabled="!text">清空</button>
    </div>

    <button class="tr__submit" type="button" :disabled="loading || !text.trim()" @click="runTranslate">
      <svg v-if="!loading" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M4 6.5h9M8.5 4v2.5c0 4.5-2.4 8-6 9.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
        <path d="M6.5 10.5c1.2 3.4 4.2 6 8.5 7M13.5 20l3.2-8.5h.6L20.5 20M14.6 17h4.4" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      <span v-else class="tr__spinner" aria-hidden="true"></span>
      {{ loading ? '翻译中…' : '立即翻译' }}
    </button>

    <p v-if="errorMsg" class="tr__error" role="alert">{{ errorMsg }}</p>

    <article v-if="result" class="tr__result" :class="{ 'tr__result--degraded': result._degraded }">
      <div class="tr__result-head">
        <span class="tr__result-lang">{{ resultLangLabel }}</span>
        <span v-if="result._degraded" class="tr__degraded-tag">服务降级·显示原文</span>
      </div>
      <p class="tr__translated" lang="auto">{{ result.translated || '（未得到译文）' }}</p>
      <p v-if="result._degraded" class="tr__degraded-reason" role="status">
        翻译服务暂时不可用{{ result._degradedReason ? `（${result._degradedReason}）` : '' }}，已先展示原文，可稍后重试或把屏幕直接给对方看。
      </p>
      <div class="tr__actions">
        <button class="tr__primary" type="button" @click="toggleSpeak">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M4.5 9.4h3.1L11.2 6.2v11.6L7.6 14.6H4.5z" fill="currentColor" />
            <path v-if="!speaking" d="M15 9.6a3.6 3.6 0 0 1 0 4.8" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
            <path v-else d="m15 9.5 4 5M19 9.5l-4 5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
          </svg>
          {{ speaking ? '停止' : '朗读译文' }}
        </button>
        <button class="tr__ghost" type="button" @click="copyResult">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <rect x="8" y="8" width="12" height="12" rx="2" fill="none" stroke="currentColor" stroke-width="1.8" />
            <path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
          </svg>
          {{ copied ? '已复制' : '复制' }}
        </button>
        <button class="tr__ghost" type="button" :disabled="loading" @click="runTranslate">重译</button>
      </div>
    </article>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { fetchTranslate } from '../api/extension.js'
import { speakSmart, stopSpeaking } from '../utils/speech.js'

const props = defineProps({
  /** 父组件当前转写文本，供「带入最近转写」一键填充 */
  sourceText: { type: String, default: '' }
})

const LANGS = [
  { code: 'en', label: '英语' },
  { code: 'ja', label: '日语' },
  { code: 'ko', label: '韩语' },
  { code: 'fr', label: '法语' },
  { code: 'es', label: '西班牙语' },
  { code: 'de', label: '德语' },
  { code: 'ru', label: '俄语' }
]

/** in=外语→中文（source 可选 auto）；out=中文→外语（target 为所选语言） */
const direction = ref('in')
const sourceLang = ref('auto')
const targetLang = ref('en')
const text = ref('')
const loading = ref(false)
const errorMsg = ref('')
const result = ref(null)
const speaking = ref(false)
const copied = ref(false)
let copiedTimer = null

/** 当前方向下被高亮的语言码 */
const activeLang = computed(() => (direction.value === 'in' ? sourceLang.value : targetLang.value))

const resultLangLabel = computed(() => {
  if (!result.value) return ''
  const code = result.value.targetLang || 'zh'
  if (code === 'zh') return '中文译文'
  return `${LANGS.find((l) => l.code === code)?.label || code}译文`
})

function pickLang (code) {
  if (direction.value === 'in') {
    sourceLang.value = code
  } else {
    targetLang.value = code
  }
}

function bringTranscript () {
  if (props.sourceText) text.value = props.sourceText.slice(0, 2000)
}

function clearText () {
  text.value = ''
  errorMsg.value = ''
}

async function runTranslate () {
  const q = text.value.trim()
  if (!q) {
    errorMsg.value = '请先输入要翻译的文字'
    return
  }
  loading.value = true
  errorMsg.value = ''
  stopSpeaking()
  speaking.value = false
  try {
    const payload = direction.value === 'in'
      ? { text: q, source: sourceLang.value, target: 'zh' }
      : { text: q, source: 'zh', target: targetLang.value }
    const data = await fetchTranslate(payload)
    result.value = JSON.parse(data.resultJson)
  } catch (e) {
    result.value = null
    errorMsg.value = e.message || '翻译失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function toggleSpeak () {
  if (speaking.value) {
    stopSpeaking()
    speaking.value = false
    return
  }
  const spoken = result.value?.translated
  if (!spoken) return
  speaking.value = true
  Promise.resolve(speakSmart(spoken, { rate: 0.95, source: 'translate-panel' }))
    .catch(() => {})
    .finally(() => { speaking.value = false })
}

async function copyResult () {
  const value = result.value?.translated
  if (!value) return
  try {
    await navigator.clipboard.writeText(value)
    copied.value = true
    if (copiedTimer) clearTimeout(copiedTimer)
    copiedTimer = setTimeout(() => { copied.value = false }, 1800)
  } catch (e) {
    // 非安全上下文或剪贴板权限被拒：静默失败，用户仍可长按选择文本
  }
}

onBeforeUnmount(() => {
  stopSpeaking()
  if (copiedTimer) clearTimeout(copiedTimer)
})
</script>

<style scoped lang="scss">
.tr {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.tr__intro {
  margin: 0;
  padding: 12px 16px;
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-text-sub);
  background-color: var(--c-primary-soft);
  border-left: 3px solid var(--c-primary);
  border-radius: var(--radius);
}

.tr__dir {
  align-self: stretch;

  :deep(.seg__item) {
    flex: 1 1 0;
  }
}

.tr__langs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tr__lang {
  min-height: 38px;
  padding: 0 14px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: var(--c-surface);
  border: 1.5px solid var(--c-border);
  border-radius: var(--radius-pill, 999px);
  cursor: pointer;
  transition: all 0.15s ease;

  &:hover {
    border-color: var(--c-primary);
    color: var(--c-primary);
  }

  &--on,
  &--on:hover {
    color: #fff;
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-btn);
  }
}

.tr__field {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.tr__field-label {
  font-size: var(--fs-small);
  font-weight: 700;
  color: var(--c-text);
}

.tr__textarea {
  width: 100%;
  padding: 12px 14px 26px;
  font-family: inherit;
  font-size: var(--fs-body);
  line-height: 1.65;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1.5px solid var(--c-border);
  border-radius: var(--radius);
  resize: vertical;
  min-height: 104px;

  &:focus {
    outline: none;
    border-color: var(--c-primary);
  }
}

.tr__count {
  position: absolute;
  right: 12px;
  bottom: 8px;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
  pointer-events: none;
}

.tr__tools {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-top: -4px;
}

.tr__link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 0;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-primary);
  background: none;
  border: 0;
  cursor: pointer;

  svg {
    width: 16px;
    height: 16px;
  }

  &:disabled {
    color: var(--c-text-sub);
    opacity: 0.6;
    cursor: not-allowed;
  }
}

.tr__submit {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  min-height: 50px;
  padding: 0 20px;
  font-family: inherit;
  font-size: var(--fs-body);
  font-weight: 700;
  color: #fff;
  background-color: var(--c-primary-btn);
  border: 1.5px solid var(--c-primary-btn);
  border-radius: var(--radius);
  cursor: pointer;
  transition: background-color 0.15s ease, transform 0.12s ease;

  svg {
    width: 20px;
    height: 20px;
  }

  &:hover:not(:disabled) {
    background-color: var(--c-primary-dark, #1f4fd6);
    border-color: var(--c-primary-dark, #1f4fd6);
  }

  &:active:not(:disabled) {
    transform: translateY(1px);
  }

  &:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }
}

.tr__spinner {
  width: 18px;
  height: 18px;
  border: 2.5px solid rgba(255, 255, 255, 0.35);
  border-top-color: #fff;
  border-radius: 50%;
  animation: tr-spin 0.8s linear infinite;
}

@keyframes tr-spin {
  to { transform: rotate(360deg); }
}

.tr__error {
  margin: 0;
  padding: 12px 16px;
  font-size: var(--fs-small);
  font-weight: 600;
  line-height: 1.6;
  color: var(--c-danger-text, #b3352c);
  background-color: var(--c-danger-soft, #fdecea);
  border: 1px solid var(--t-coral-border, #f3c2bd);
  border-radius: var(--radius);
}

.tr__result {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px;
  background-color: var(--c-accent-soft, #eefaf5);
  border: 1px solid var(--t-sage-border, #b8e4d3);
  border-radius: var(--radius-lg, var(--radius));

  &--degraded {
    background-color: var(--c-quartary-soft, #fff7ec);
    border-color: var(--t-apricot-border, #f0c98f);
  }
}

.tr__result-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.tr__result-lang {
  padding: 3px 10px;
  font-size: var(--fs-tiny);
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #fff;
  background-color: var(--c-accent, #1f9d72);
  border-radius: var(--radius-pill, 999px);
}

.tr__degraded-tag {
  font-size: var(--fs-tiny);
  font-weight: 700;
  color: var(--c-quartary-text, #9a5b12);
}

.tr__translated {
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--fs-xlarge, var(--fs-large));
  font-weight: 700;
  line-height: 1.6;
  color: var(--c-text);
  word-break: break-word;
}

.tr__degraded-reason {
  margin: 0;
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-quartary-text, #9a5b12);
}

.tr__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tr__primary,
.tr__ghost {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 44px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  border-radius: var(--radius-sm);
  cursor: pointer;

  svg {
    width: 17px;
    height: 17px;
  }
}

.tr__primary {
  color: #fff;
  background-color: var(--c-accent, #1f9d72);
  border: 1.5px solid var(--c-accent, #1f9d72);

  &:hover {
    filter: brightness(0.95);
  }
}

.tr__ghost {
  color: var(--c-text-sub);
  background-color: var(--c-surface);
  border: 1.5px solid var(--c-border-strong);

  &:hover:not(:disabled) {
    color: var(--c-text);
    border-color: var(--c-text-sub);
  }

  &:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }
}

@media (max-width: 480px) {
  .tr__actions .tr__primary,
  .tr__actions .tr__ghost {
    flex: 1 1 auto;
    justify-content: center;
  }
}
</style>
