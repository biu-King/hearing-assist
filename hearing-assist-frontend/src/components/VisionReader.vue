<template>
  <div class="vr">
    <p class="vr__intro">
      拍下药盒、说明书、单据或通知，AI 帮你把关键信息整理成大字，并可朗读给你听。
      识别结果仅供参考，用药剂量与金额请以纸质原件和医生、药师或柜台人员为准。
    </p>

    <!-- 识别类型：药品 / 单据 / 文件，决定提示词优先抽取哪些字段 -->
    <div class="seg vr__kinds" role="group" aria-label="识别类型">
      <button
        v-for="k in KINDS"
        :key="k.key"
        type="button"
        class="seg__item"
        :class="{ 'seg__item--active': kind === k.key }"
        :aria-pressed="kind === k.key"
        @click="kind = k.key"
      >
        {{ k.label }}
      </button>
    </div>

    <!-- 拍照 / 相册：两个入口分开，手机上直接调起后置摄像头 -->
    <div class="vr__pick-row">
      <button class="vr__pick-btn vr__pick-btn--camera" type="button" :disabled="loading" @click="cameraInput?.click()">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M4 8.2h2.6L8 6h8l1.4 2.2H20a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9.2a1 1 0 0 1 1-1z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
          <circle cx="12" cy="13.4" r="3.3" fill="none" stroke="currentColor" stroke-width="1.8" />
        </svg>
        拍照识别
      </button>
      <button class="vr__pick-btn" type="button" :disabled="loading" @click="albumInput?.click()">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <rect x="3.5" y="5" width="17" height="14" rx="2" fill="none" stroke="currentColor" stroke-width="1.8" />
          <circle cx="8.6" cy="10" r="1.4" fill="currentColor" />
          <path d="m4.5 17 4.6-4.4 3.2 3 2.4-2.2 4.8 4.6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        从相册选择
      </button>
      <input ref="cameraInput" type="file" accept="image/*" capture="environment" class="vr__file" @change="onPick" />
      <input ref="albumInput" type="file" accept="image/*" class="vr__file" @change="onPick" />
    </div>

    <!-- 可选的补充说明：帮助模型在复杂画面里聚焦 -->
    <input
      v-model="hint"
      class="vr__hint"
      type="text"
      maxlength="200"
      placeholder="想让助手重点看什么？（可选，如：用法用量、总金额）"
      :disabled="loading"
    />

    <!-- 图片预览 + 识别状态 -->
    <div v-if="previewUrl" class="vr__preview">
      <img :src="previewUrl" alt="本次拍摄的图片预览" />
      <div v-if="loading" class="vr__loading" role="status">
        <span class="vr__spinner" aria-hidden="true"></span>
        正在识别，通常需要 3–10 秒，请稍候…
      </div>
    </div>

    <p v-if="errorMsg" class="vr__error" role="alert">
      {{ errorMsg }}
    </p>

    <div v-if="errorMsg && previewUrl && !loading" class="vr__retry-row">
      <button class="vr__primary" type="button" @click="runRecognize">重新识别</button>
    </div>

    <!-- 识别结果 -->
    <article v-if="result" class="vr__result" :class="{ 'vr__result--degraded': result._degraded }">
      <div class="vr__result-head">
        <span class="vr__badge">{{ kindLabel }}</span>
        <h3 class="vr__title">{{ result.title || '识别结果' }}</h3>
      </div>

      <p v-if="result._degraded" class="vr__degraded" role="status">
        AI 识别服务暂时不可用{{ result._degradedReason ? `（${result._degradedReason}）` : '' }}，请换一张更清晰的照片重试，或直接查看纸质原件。
      </p>

      <p v-if="result.summary" class="vr__summary">{{ result.summary }}</p>

      <dl v-if="result.items && result.items.length" class="vr__items">
        <div v-for="(it, i) in result.items" :key="i" class="vr__item">
          <dt>{{ it.label }}</dt>
          <dd>{{ it.value }}</dd>
        </div>
      </dl>

      <ul v-if="result.warnings && result.warnings.length" class="vr__warnings">
        <li v-for="(w, i) in result.warnings" :key="i">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M12 3.6 21 19.5H3z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
            <path d="M12 10v4" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" />
            <circle cx="12" cy="16.9" r="1.05" fill="currentColor" stroke="none" />
          </svg>
          {{ w }}
        </li>
      </ul>

      <div class="vr__actions">
        <button class="vr__primary" type="button" @click="toggleSpeak">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M4.5 9.4h3.1L11.2 6.2v11.6L7.6 14.6H4.5z" fill="currentColor" />
            <path v-if="!speaking" d="M15 9.6a3.6 3.6 0 0 1 0 4.8" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
            <path v-else d="m15 9.5 4 5M19 9.5l-4 5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
          </svg>
          {{ speaking ? '停止朗读' : '朗读结果' }}
        </button>
        <button class="vr__ghost" type="button" :disabled="loading" @click="runRecognize">再识别一次</button>
        <button class="vr__ghost" type="button" :disabled="loading" @click="resetAll">换一张</button>
      </div>
    </article>

    <p class="vr__privacy">图片仅用于本次 AI 识别，不会作为沟通记录保存；请避免拍摄他人隐私信息。</p>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { fetchVisionRead } from '../api/extension.js'
import { speakSmart, stopSpeaking } from '../utils/speech.js'

const KINDS = [
  { key: 'medicine', label: '读药' },
  { key: 'receipt', label: '读单据' },
  { key: 'document', label: '读文件' }
]

const kind = ref('medicine')
const hint = ref('')
const previewUrl = ref('')
const loading = ref(false)
const errorMsg = ref('')
const result = ref(null)
const speaking = ref(false)

const cameraInput = ref(null)
const albumInput = ref(null)

const kindLabel = computed(() => KINDS.find((k) => k.key === kind.value)?.label || '识别结果')

/** 选择图片后：压缩到最长边 1280 的 JPEG data URL，控制上传体积（手机原图常达 4–8MB）。 */
function fileToCompressedDataUrl (file) {
  return new Promise((resolve, reject) => {
    if (!file || !file.type.startsWith('image/')) {
      reject(new Error('请选择图片文件（JPG、PNG 等）'))
      return
    }
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('读取图片失败，请重试'))
    reader.onload = () => {
      const img = new Image()
      img.onerror = () => reject(new Error('图片解码失败，可能是不支持的格式（如 iPhone 的 HEIC），请改用 JPG 或 PNG'))
      img.onload = () => {
        const MAX_EDGE = 1280
        let width = img.naturalWidth || img.width
        let height = img.naturalHeight || img.height
        if (width > MAX_EDGE || height > MAX_EDGE) {
          if (width >= height) {
            height = Math.round((height * MAX_EDGE) / width)
            width = MAX_EDGE
          } else {
            width = Math.round((width * MAX_EDGE) / height)
            height = MAX_EDGE
          }
        }
        const canvas = document.createElement('canvas')
        canvas.width = width
        canvas.height = height
        const ctx = canvas.getContext('2d')
        // JPEG 无透明通道，先铺白底，避免 PNG 透明区压成黑色
        ctx.fillStyle = '#ffffff'
        ctx.fillRect(0, 0, width, height)
        ctx.drawImage(img, 0, 0, width, height)
        resolve(canvas.toDataURL('image/jpeg', 0.82))
      }
      img.src = String(reader.result)
    }
    reader.readAsDataURL(file)
  })
}

async function onPick (event) {
  const file = event.target.files && event.target.files[0]
  // 清空 value，允许用户两次选择同一张图也能触发 change
  event.target.value = ''
  if (!file) return
  errorMsg.value = ''
  try {
    previewUrl.value = await fileToCompressedDataUrl(file)
    await runRecognize()
  } catch (e) {
    errorMsg.value = e.message || '图片处理失败，请换一张试试'
  }
}

async function runRecognize () {
  if (!previewUrl.value) {
    errorMsg.value = '请先拍照或选择一张图片'
    return
  }
  loading.value = true
  errorMsg.value = ''
  try {
    const data = await fetchVisionRead({
      image: previewUrl.value,
      kind: kind.value,
      hint: hint.value.trim()
    })
    const parsed = JSON.parse(data.resultJson)
    result.value = parsed
    if (parsed && parsed._degraded && parsed._degradedReason) {
      // 降级结构仍展示兜底文案，同时在控制台留痕便于排查
      console.warn('[VisionReader] degraded:', parsed._degradedReason)
    }
  } catch (e) {
    result.value = null
    errorMsg.value = e.message || '识别失败，请检查网络后重试'
  } finally {
    loading.value = false
  }
}

function buildSpeakText () {
  const r = result.value
  if (!r) return ''
  const parts = [r.title, r.summary]
  if (Array.isArray(r.items)) {
    r.items.forEach((it) => parts.push(`${it.label}：${it.value}`))
  }
  if (Array.isArray(r.warnings) && r.warnings.length) {
    parts.push(`注意事项：${r.warnings.join('；')}`)
  }
  return parts.filter(Boolean).join('。')
}

function toggleSpeak () {
  if (speaking.value) {
    stopSpeaking()
    speaking.value = false
    return
  }
  const text = buildSpeakText()
  if (!text) return
  speaking.value = true
  Promise.resolve(speakSmart(text, { rate: 0.95, source: 'vision-reader' }))
    .catch(() => {})
    .finally(() => { speaking.value = false })
}

function resetAll () {
  stopSpeaking()
  speaking.value = false
  previewUrl.value = ''
  result.value = null
  errorMsg.value = ''
  hint.value = ''
}

onBeforeUnmount(() => {
  stopSpeaking()
})
</script>

<style scoped lang="scss">
.vr {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vr__intro {
  margin: 0;
  padding: 12px 16px;
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-text-sub);
  background-color: var(--c-primary-soft);
  border-left: 3px solid var(--c-primary);
  border-radius: var(--radius);
}

.vr__kinds {
  align-self: flex-start;
}

.vr__file {
  display: none;
}

.vr__pick-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.vr__pick-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-height: 48px;
  padding: 0 18px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1.5px solid var(--c-border-strong);
  border-radius: var(--radius);
  cursor: pointer;
  transition: border-color 0.15s ease, color 0.15s ease, transform 0.12s ease;

  svg {
    width: 20px;
    height: 20px;
    flex: none;
  }

  &:hover:not(:disabled) {
    border-color: var(--c-primary);
    color: var(--c-primary);
  }

  &:active:not(:disabled) {
    transform: translateY(1px);
  }

  &:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  &--camera {
    color: #fff;
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-btn);

    &:hover:not(:disabled) {
      color: #fff;
      background-color: var(--c-primary-dark, #1f4fd6);
      border-color: var(--c-primary-dark, #1f4fd6);
    }
  }
}

.vr__hint {
  width: 100%;
  min-height: 44px;
  padding: 10px 14px;
  font-family: inherit;
  font-size: var(--fs-small);
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1.5px solid var(--c-border);
  border-radius: var(--radius);

  &:focus {
    outline: none;
    border-color: var(--c-primary);
  }
}

.vr__preview {
  position: relative;
  overflow: hidden;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);

  img {
    display: block;
    width: 100%;
    max-height: 340px;
    object-fit: contain;
    background-color: #f2f4f8;
  }
}

.vr__loading {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-primary);
}

.vr__spinner {
  width: 18px;
  height: 18px;
  flex: none;
  border: 2.5px solid var(--c-primary-soft);
  border-top-color: var(--c-primary);
  border-radius: 50%;
  animation: vr-spin 0.8s linear infinite;
}

@keyframes vr-spin {
  to { transform: rotate(360deg); }
}

.vr__error {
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

.vr__retry-row {
  display: flex;
}

.vr__result {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg, var(--radius));

  &--degraded {
    border-color: var(--t-apricot-border, #f0c98f);
    background-color: var(--c-quartary-soft, #fff7ec);
  }
}

.vr__result-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.vr__badge {
  flex: none;
  padding: 3px 10px;
  font-size: var(--fs-tiny);
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #fff;
  background-color: var(--c-primary);
  border-radius: var(--radius-pill, 999px);
}

.vr__title {
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--fs-large);
  font-weight: 700;
  line-height: 1.4;
  color: var(--c-text);
}

.vr__degraded {
  margin: 0;
  padding: 10px 14px;
  font-size: var(--fs-small);
  font-weight: 600;
  line-height: 1.6;
  color: var(--c-quartary-text, #9a5b12);
  background-color: var(--c-surface);
  border-left: 3px solid var(--c-quartary, #e8a33d);
  border-radius: var(--radius-sm);
}

.vr__summary {
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.7;
  color: var(--c-text);
}

.vr__items {
  display: flex;
  flex-direction: column;
  margin: 0;
  overflow: hidden;
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  background-color: var(--c-surface);
}

.vr__item {
  display: grid;
  grid-template-columns: 96px 1fr;
  gap: 10px;
  padding: 11px 14px;
  border-bottom: 1px solid var(--c-border);

  &:last-child {
    border-bottom: 0;
  }

  dt {
    font-size: var(--fs-tiny);
    font-weight: 700;
    line-height: 1.6;
    color: var(--c-text-sub);
  }

  dd {
    margin: 0;
    font-size: var(--fs-small);
    line-height: 1.65;
    color: var(--c-text);
    word-break: break-word;
  }
}

.vr__warnings {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;

  li {
    display: flex;
    align-items: flex-start;
    gap: 8px;
    padding: 10px 12px;
    font-size: var(--fs-small);
    font-weight: 600;
    line-height: 1.6;
    color: var(--c-quartary-text, #9a5b12);
    background-color: var(--c-quartary-soft, #fff7ec);
    border-radius: var(--radius-sm);

    svg {
      width: 17px;
      height: 17px;
      flex: none;
      margin-top: 2px;
    }
  }
}

.vr__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.vr__primary,
.vr__ghost {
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
  transition: transform 0.12s ease, background-color 0.15s ease, border-color 0.15s ease;

  svg {
    width: 17px;
    height: 17px;
  }
}

.vr__primary {
  color: #fff;
  background-color: var(--c-primary-btn);
  border: 1.5px solid var(--c-primary-btn);

  &:hover {
    background-color: var(--c-primary-dark, #1f4fd6);
    border-color: var(--c-primary-dark, #1f4fd6);
  }
}

.vr__ghost {
  color: var(--c-text-sub);
  background-color: transparent;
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

.vr__privacy {
  margin: 0;
  font-size: var(--fs-tiny);
  line-height: 1.6;
  color: var(--c-text-sub);
}

@media (max-width: 480px) {
  .vr__item {
    grid-template-columns: 1fr;
    gap: 3px;
  }

  .vr__pick-btn {
    flex: 1 1 100%;
    justify-content: center;
  }

  .vr__actions .vr__primary,
  .vr__actions .vr__ghost {
    flex: 1 1 auto;
    justify-content: center;
  }
}
</style>
