<template>
  <!-- ============ 大屏变体：紧凑控制坞（供 SubtitleStage 复用录音逻辑） ============ -->
  <div v-if="variant === 'stage'" class="stage-rec">
    <div class="stage-rec__row">
      <button
        class="mic"
        :class="{ 'mic--rec': state === 'recording', 'mic--busy': state === 'processing' }"
        :disabled="disabled || state === 'processing'"
        :aria-label="buttonText"
        @click="onMainButton"
      >
        <span class="mic__ring" aria-hidden="true"></span>
        <span class="mic__icon" aria-hidden="true">
          <svg v-if="state === 'recording'" viewBox="0 0 24 24">
            <rect x="6.5" y="6.5" width="11" height="11" rx="2.5" />
          </svg>
          <svg v-else viewBox="0 0 24 24">
            <path d="M12 3.6a2.9 2.9 0 0 0-2.9 2.9v5.9a2.9 2.9 0 0 0 5.8 0V6.5A2.9 2.9 0 0 0 12 3.6z" />
            <path d="M5.6 11.4a6.4 6.4 0 0 0 12.8 0" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
            <path d="M12 17.8V21" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
          </svg>
        </span>
      </button>

      <div class="stage-rec__info">
        <span class="stage-rec__state" :class="`is-${state}`">{{ stateText }}</span>
        <span class="stage-rec__time">{{ formattedTime }}</span>
        <span class="stage-rec__hint">{{ disabled ? '请先同意隐私说明' : hintText }}</span>
      </div>
    </div>

    <p v-if="state === 'processing'" class="stage-rec__note" role="status">
      {{ processingText }}（已等待 {{ processingSeconds }} 秒）
    </p>
    <p v-else-if="attemptHint" class="stage-rec__note" role="status">{{ attemptHint }}</p>

    <span
      v-if="state === 'processing'"
      class="stage-rec__progress"
      role="progressbar"
      aria-label="识别处理中"
    >
      <span class="stage-rec__progress-bar"></span>
    </span>

    <p v-if="errorMsg" class="stage-rec__error" role="alert">{{ errorMsg }}</p>

    <button
      v-if="errorMsg && pendingWav && state === 'idle'"
      class="stage-rec__retry"
      type="button"
      @click="retryUpload"
    >
      <svg class="retry__icon" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M20 11.5A8 8 0 1 1 17.4 6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
        <path d="M20 3.5v4.2h-4.2" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      用这段录音重试
    </button>
  </div>

  <!-- ============ 常规变体：完整录音面板 ============ -->
  <section v-else class="recorder" aria-labelledby="recorder-title">
    <h2 id="recorder-title" class="panel-title panel-title--record">
      <span class="step step--record" aria-hidden="true">
        <svg viewBox="0 0 24 24">
          <rect x="9" y="3" width="6" height="11" rx="3" />
          <path d="M5.5 11.5a6.5 6.5 0 0 0 13 0" />
          <path d="M12 18v3" />
        </svg>
      </span> 开始录音
    </h2>

    <div class="recorder__core">
      <!-- 状态指示灯：录音中红色闪烁，配合文字说明，兼顾听力与色彩识别障碍 -->
      <div class="indicator" :class="`indicator--${state}`" aria-hidden="true">
        <span class="indicator__dot"></span>
        <span class="indicator__text">{{ stateText }}</span>
      </div>

      <p class="timer" aria-live="polite">
        <span class="visually-hidden">已录制时长</span>{{ formattedTime }}
      </p>

      <button
        class="btn btn--main"
        :class="{ 'btn--danger': state === 'recording', 'btn--busy': state === 'processing' }"
        :disabled="disabled || state === 'processing'"
        @click="onMainButton"
      >
        <span class="btn__wave" aria-hidden="true">
          <span class="soundwave"><span /><span /><span /><span /><span /></span>
        </span>
        {{ buttonText }}
      </button>

      <p class="hint">{{ hintText }}</p>

      <!-- 处理进度条：识别/生成摘要时的可视反馈 -->
      <div v-if="state === 'processing'" class="progress" role="progressbar" aria-label="识别处理中">
        <span class="progress__bar"></span>
      </div>
    </div>

    <!-- M5 VAD 自动分段开关：可随时回退到手动模式 -->
    <div class="vad-toggle">
      <label class="vad-toggle__switch">
        <input v-model="vadOn" type="checkbox" :disabled="state === 'recording' || state === 'processing'" />
        <span>自动分段（边说边出字）</span>
      </label>
      <select v-model="vadLevel" class="vad-toggle__select" aria-label="自动分段灵敏度"
              :disabled="!vadOn"
              title="先勾选左侧「自动分段（边说边出字）」，灵敏度才会生效；录音中也可随时调整">
        <option value="low">低灵敏度</option>
        <option value="medium">中灵敏度</option>
        <option value="high">高灵敏度</option>
      </select>
      <!-- 未开启自动分段时明确告知依赖关系，避免下拉看起来「点了没反应」 -->
      <p v-if="!vadOn" class="vad-toggle__hint">
        勾选左侧「自动分段（边说边出字）」后，说完停顿约 1 秒会自动切段上屏，灵敏度届时可选。
      </p>
      <!-- 环境很吵时自动抬高分段门槛，这里告诉用户一句，避免「怎么老是切错」的无解感 -->
      <p v-else-if="noiseAdjusted" class="vad-toggle__note" role="status">
        环境较吵，已自动提高分段门槛；仍切得不对可直接把灵敏度调高一档（录音中也能调）。
      </p>
    </div>

    <!-- 录音回放：确认自己说了什么，识别不准时可及时发现 -->
    <div v-if="previewUrl" class="preview">
      <span class="preview__label">试听本次录音</span>
      <audio :src="previewUrl" controls class="preview__audio"></audio>
    </div>

    <!-- 处理进度：显示重试次数与已等待时长，长时间等待时用户不会以为「卡死」 -->
    <p v-if="state === 'processing'" class="alert alert--info" role="status">
      {{ processingText }}（已等待 {{ processingSeconds }} 秒）
    </p>
    <p v-else-if="attemptHint" class="alert alert--info" role="status">
      {{ attemptHint }}
    </p>

    <p v-if="errorMsg" class="alert alert--error" role="alert">
      {{ errorMsg }}
    </p>

    <!-- 上传失败后可复用同一段录音重试，无需重新说一遍 -->
    <button
      v-if="errorMsg && pendingWav && state === 'idle'"
      class="btn btn--retry"
      @click="retryUpload"
    >
      <svg class="retry__icon" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M20 11.5A8 8 0 1 1 17.4 6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
        <path d="M20 3.5v4.2h-4.2" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      用这段录音重试
    </button>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { WavRecorder, blobToWav, MAX_RECORD_MS } from '../utils/wavRecorder.js'
import { uploadAudioWithRetry } from '../api/communication.js'
import { VadDetector } from '../utils/vad.js'
import { toUserMessage } from '../utils/safeMessage.js'

const props = defineProps({
  /** 未同意隐私说明时为 true，禁用录音 */
  disabled: { type: Boolean, default: false },
  /** 显示变体：normal(完整面板) | stage(大屏紧凑控制) */
  variant: { type: String, default: 'normal' },
  /** 识别语种（M4） */
  language: { type: String, default: 'MANDARIN' },
  /** 拾音方式：near 贴近说话 / far 手机放桌上（远场识别模型） */
  pickup: { type: String, default: 'near' },
  /** 沟通场景（M1） */
  scene: { type: String, default: 'daily' },
  /** VAD 自动分段开关（M5） */
  vadEnabled: { type: Boolean, default: false },
  /** VAD 灵敏度：low | medium | high */
  vadSensitivity: { type: String, default: 'medium' }
})

const emit = defineEmits(['success', 'update:vadEnabled', 'update:vadSensitivity', 'state'])

const recorder = new WavRecorder()

/** VAD 开关的本地副本（与父组件 v-model 同步） */
const vadOn = ref(props.vadEnabled)
const vadLevel = ref(props.vadSensitivity)
watch(vadOn, (v) => emit('update:vadEnabled', v))
watch(vadLevel, (v) => {
  emit('update:vadSensitivity', v)
  // 录音中切换档位时热更新到正在运行的 VAD，无需停止重录
  if (vadDetector && typeof vadDetector.setSensitivity === 'function') {
    vadDetector.setSensitivity(v)
  }
})
/* 父组件在 onMounted 里从 localStorage 恢复设置时，prop 会晚于本组件初始化到达，
   必须反向同步进本地副本，否则刷新后勾选/档位总是显示默认值（看起来像设置没生效）。 */
watch(() => props.vadEnabled, (v) => { vadOn.value = !!v })
watch(() => props.vadSensitivity, (v) => { if (v) vadLevel.value = v })

/** idle(待录制) | recording(录音中) | processing(识别中) */
const state = ref('idle')

/* 把录音状态抛给父组件：顶栏的快捷录音按钮要跟着变。
   录音是本工具的核心动作，用户在页面上滚到哪儿，
   都应该能一眼看到「现在到底在不在录」——不能只有按钮变色。 */
watch(state, (v) => emit('state', v), { immediate: true })

const elapsedMs = ref(0)
const errorMsg = ref('')
const processingText = ref('')
const processingSeconds = ref(0)
const attemptHint = ref('')
const previewUrl = ref('')
/** 已转好的 WAV，上传失败时保留，供「重试」复用 */
const pendingWav = ref(null)

let timerId = null
let processingTimerId = null
let previewObjectUrl = ''
/** VAD 检测器（M5）：仅在 vadEnabled 时创建 */
let vadDetector = null
/** 噪声状态轮询定时器 */
let noiseTimerId = null
/** VAD 切段时的回调，指向当前录音实例的 stop */
let vadStopCallback = null
/** 本段是否由 VAD 自动切分（影响提示文案） */
const vadSegmentCount = ref(0)

/** 环境噪声是否已把分段门槛自动抬高（嘈杂环境下的自我保护） */
const noiseAdjusted = ref(false)

const formattedTime = computed(() => format(elapsedMs.value))

const stateText = computed(() => {
  if (state.value === 'recording') return '正在录音'
  if (state.value === 'processing') return '正在识别'
  return '等待录音'
})

const buttonText = computed(() => {
  if (props.disabled) return '需先同意隐私说明'
  if (state.value === 'recording') return '停止并识别'
  if (state.value === 'processing') return '处理中…'
  return '开始录音'
})

const hintText = computed(() => {
  if (props.disabled) return '请先阅读并同意页面上的隐私说明，才能使用录音功能'
  if (vadOn.value && state.value === 'recording') return '自动分段已开启：说完后停顿约 1 秒会自动上屏，继续说下一句即可'
  if (state.value === 'recording') return `请让对方说清楚些，最长可录 ${MAX_RECORD_MS / 1000} 秒`
  if (state.value === 'processing') return '正在上传并生成结构化摘要，请勿关闭页面'
  return '点击按钮开始录音，再次点击即完成识别'
})

function onMainButton () {
  if (props.disabled) return
  if (state.value === 'idle') {
    startRecording()
  } else if (state.value === 'recording') {
    stopAndRecognize()
  }
}

async function startRecording () {
  errorMsg.value = ''
  attemptHint.value = ''
  clearPreview()
  try {
    await recorder.start(() => stopAndRecognize())
    elapsedMs.value = 0
    state.value = 'recording'
    timerId = window.setInterval(() => {
      elapsedMs.value += 200
    }, 200)

    // M5：VAD 模式——监听音量，静音满阈值自动切段
    if (vadOn.value && recorder.stream) {
      vadDetector = new VadDetector(recorder.stream, {
        sensitivity: vadLevel.value,
        onSegmentEnd: () => onVadSegmentEnd()
      })
      vadDetector.start()
      vadSegmentCount.value = 0
      noiseAdjusted.value = false
      // 每秒看一眼底噪估计：环境变吵时提示用户，而不是默默改变行为
      noiseTimerId = window.setInterval(() => {
        if (vadDetector) noiseAdjusted.value = vadDetector.noiseAdjusted
      }, 1000)
    }
  } catch (e) {
    state.value = 'idle'
    errorMsg.value = describeMicError(e)
  }
}

/**
 * VAD 自动切段：停止当前录音 → 上传识别 → 自动开始下一段。
 * 复用手动模式的整条链路，仅触发方式不同，后端无需改造。
 */
async function onVadSegmentEnd () {
  if (state.value !== 'recording') return
  vadSegmentCount.value += 1
  attemptHint.value = `已自动切分第 ${vadSegmentCount.value} 段，正在识别…`
  await stopAndRecognize(true)
  // 上传完成后自动开始下一段（保持麦克风开启），形成"边说边出字"
  if (state.value === 'idle' && !errorMsg.value && !props.disabled) {
    attemptHint.value = `第 ${vadSegmentCount.value} 段已上屏，请继续说…`
    await startRecording()
  }
}

async function stopAndRecognize (auto = false) {
  if (state.value !== 'recording') return
  stopTimer()
  // 停止 VAD 检测，避免切段过程中重复触发
  if (vadDetector) {
    await vadDetector.stop()
    vadDetector = null
  }
  if (noiseTimerId) {
    window.clearInterval(noiseTimerId)
    noiseTimerId = null
  }
  noiseAdjusted.value = false
  state.value = 'processing'
  processingText.value = auto ? '检测到停顿，正在识别这一段…' : '正在转换音频格式并识别…'

  try {
    const rawBlob = await recorder.stop()
    if (!rawBlob || rawBlob.size === 0) {
      throw new Error('没有录到声音，请检查麦克风后重试')
    }

    // 关键步骤：WebM → 16kHz / 单声道 / 16bit WAV
    const wavBlob = await blobToWav(rawBlob)
    setPreview(wavBlob)
    pendingWav.value = wavBlob

    await doUpload(wavBlob)
  } catch (e) {
    finishProcessing()
    errorMsg.value = toUserMessage(e.message || String(e))
  }
}

/**
 * 上传并处理，带自动重试。失败后 pendingWav 仍保留，供用户手动重试。
 */
async function doUpload (wavBlob) {
  errorMsg.value = ''
  attemptHint.value = ''
  state.value = 'processing'
  processingText.value = '正在识别语音并生成摘要…'
  startProcessingTimer()

  try {
    const data = await uploadAudioWithRetry(wavBlob, {
      language: props.language,
      pickup: props.pickup,
      scene: props.scene,
      onAttempt: (attempt, total) => {
        if (attempt > 1) {
          attemptHint.value = `网络或服务波动，正在自动重试（第 ${attempt}/${total} 次）…`
        }
      }
    })
    finishProcessing()
    pendingWav.value = null
    elapsedMs.value = 0
    emit('success', data)
  } catch (e) {
    finishProcessing()
    errorMsg.value = toUserMessage(e.message || String(e))
  }
}

function retryUpload () {
  if (pendingWav.value) doUpload(pendingWav.value)
}

function finishProcessing () {
  state.value = 'idle'
  processingText.value = ''
  attemptHint.value = ''
  stopProcessingTimer()
}

function startProcessingTimer () {
  stopProcessingTimer()
  processingSeconds.value = 0
  processingTimerId = window.setInterval(() => {
    processingSeconds.value += 1
  }, 1000)
}

function stopProcessingTimer () {
  if (processingTimerId) {
    window.clearInterval(processingTimerId)
    processingTimerId = null
  }
}

function stopTimer () {
  if (timerId) {
    window.clearInterval(timerId)
    timerId = null
  }
}

function setPreview (blob) {
  clearPreview()
  previewObjectUrl = URL.createObjectURL(blob)
  previewUrl.value = previewObjectUrl
}

function clearPreview () {
  if (previewObjectUrl) {
    URL.revokeObjectURL(previewObjectUrl)
    previewObjectUrl = ''
  }
  previewUrl.value = ''
}

function format (ms) {
  const total = Math.floor(ms / 1000)
  const mm = String(Math.floor(total / 60)).padStart(2, '0')
  const ss = String(total % 60).padStart(2, '0')
  return `${mm}:${ss}`
}

/** 把浏览器的麦克风错误翻译成对用户友好的中文提示 */
function describeMicError (e) {
  const name = e && e.name
  if (name === 'NotAllowedError') return '麦克风权限被拒绝，请在浏览器地址栏允许使用麦克风'
  if (name === 'NotFoundError') return '未检测到麦克风设备，请确认设备已连接'
  if (name === 'NotReadableError') return '麦克风被其他程序占用，请关闭后重试'
  return (e && e.message) || '无法启动录音'
}

// 若在使用中隐私同意被撤回，强制停止录音，避免「未同意却仍在采集声音」
watch(
  () => props.disabled,
  (isDisabled) => {
    if (isDisabled && recorder.recording) {
      recorder.stop().then(() => {
        state.value = 'idle'
        stopTimer()
      })
    }
  }
)

onBeforeUnmount(() => {
  stopTimer()
  stopProcessingTimer()
  clearPreview()
  if (vadDetector) vadDetector.stop()
  if (recorder.recording) recorder.stop()
})
</script>

<style scoped lang="scss">
.recorder {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

/* 前缀图标：录音是「操作」，用暖橙红实心底与内容区区分，
   形状（麦克风）本身也能表意。 */
.panel-title .step--record {
  background-color: var(--c-danger-mark);
  border-color: var(--c-danger-mark);

  svg {
    width: 20px;
    height: 20px;
    fill: none;
    stroke: #ffffff;
    stroke-width: 2;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
}

.recorder__core {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  padding: 6px 0 2px;
}

/* ============================================================
   状态指示：圆点 + 文字，不装药丸框
   录音中用危险色，处理中用主色，空闲用中性色
   ============================================================ */
.indicator {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 0;
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  transition: color 0.2s var(--ease);

  &__dot {
    width: 9px;
    height: 9px;
    border-radius: 50%;
    background-color: var(--c-border-strong);
  }

  &--recording {
    color: var(--c-danger);

    .indicator__dot {
      background-color: var(--c-danger-mark);
      animation: pulse 1s infinite;
    }
  }

  &--processing {
    color: var(--c-primary);

    .indicator__dot {
      background-color: var(--c-primary);
      animation: pulse 1s infinite;
    }
  }
}

@keyframes pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.35;
    transform: scale(1.25);
  }
}

/* 计时器：等宽数字 + 细下划线，不用药丸底 */
.timer {
  padding: 0 0 4px;
  font-family: var(--font-num);
  font-size: var(--fs-xl);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  letter-spacing: 4px;
  color: var(--c-text);
  background-color: transparent;
  border-bottom: 1px solid var(--c-border);
}

.btn--main {
  width: 100%;
  min-height: 84px;
  font-size: var(--fs-h2);
  letter-spacing: 0.04em;
  font-family: var(--font-display);
  font-weight: 600;
}

/* 空闲态：极淡的呼吸光圈，把"这是核心操作"说清楚，但不打扰 */
.btn--main:not(.btn--danger):not(.btn--busy):not(:disabled) {
  animation: mainBreath 3s var(--ease) infinite;
}

@keyframes mainBreath {
  /* 光晕跟随按钮本身的蓝色：v4 按钮是朱砂，光晕也是朱砂；
     v5 按钮改成讯飞蓝后，光晕若仍是红的会像一层脏边。 */
  0%, 100% { box-shadow: 0 0 0 0 rgba(30, 100, 255, 0); }
  50% { box-shadow: 0 0 0 10px rgba(30, 100, 255, 0.16); }
}

/* 录音中：三层声波涟漪向外扩散，给听障用户强烈的视觉反馈 */
.btn--main.btn--danger {
  animation: none;

  &::before,
  &::after {
    content: '';
    position: absolute;
    inset: -2px;
    border: 3px solid rgba(201, 74, 62, 0.55);
    border-radius: inherit;
    pointer-events: none;
    animation: waveRipple 1.8s ease-out infinite;
  }

  &::after {
    animation-delay: 0.9s;
  }
}

@keyframes waveRipple {
  0% { transform: scale(1); opacity: 0.8; }
  70% { opacity: 0.12; }
  100% { transform: scale(1.16); opacity: 0; }
}

@media (prefers-reduced-motion: reduce) {
  .btn--main:not(.btn--danger):not(.btn--busy):not(:disabled) {
    animation: none;
  }

  .btn--main.btn--danger::before,
  .btn--main.btn--danger::after {
    animation: none;
    opacity: 0.35;
  }
}

/* 处理中：主按钮呈"忙碌"态，避免与录音红色混淆 */
.btn--busy {
  background-color: var(--c-primary-dark);
}

.btn__wave {
  display: inline-flex;
  opacity: 0.92;
}

/* 不确定型进度条：识别与摘要生成期间持续流动，缓解长等待焦虑 */
.progress {
  position: relative;
  width: 100%;
  height: 8px;
  overflow: hidden;
  background-color: rgba(138, 106, 59, 0.12);
  border-radius: var(--radius-pill);

  &__bar {
    position: absolute;
    inset: 0 auto 0 0;
    width: 38%;
    background-image: linear-gradient(90deg, transparent, var(--c-primary), transparent);
    border-radius: var(--radius-pill);
    animation: progressSlide 1.25s var(--ease) infinite;
  }
}

@keyframes progressSlide {
  0% { transform: translateX(-110%); }
  100% { transform: translateX(300%); }
}

.btn--retry {
  width: 100%;
  min-height: 68px;
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
  border-color: var(--c-primary);
}

.btn--retry:hover {
  color: #ffffff;
  background-color: var(--c-primary-btn);
}

/* 重试按钮的小图标：与文字同色 */
.retry__icon {
  width: 20px;
  height: 20px;
  flex: none;
}

/* M5 VAD 自动分段开关：浅底圆角条，与面板内其他控件同一套边界 */
.vad-toggle {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 14px 16px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
}

.vad-toggle__switch {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text);
  cursor: pointer;

  input { width: 18px; height: 18px; accent-color: var(--c-primary); }
}

/* 噪声自适应提示 / 未开启引导：占满一行，别挤在开关旁边 */
.vad-toggle__note,
.vad-toggle__hint {
  flex: 1 0 100%;
  margin: 0;
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
}

.vad-toggle__hint {
  color: var(--c-primary-dark, #1d4ed8);
}

.vad-toggle__select:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.vad-toggle__select {
  min-height: 34px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  color: var(--c-text);
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-sm);
  cursor: pointer;

  &:hover {
    border-color: var(--c-border-strong);
  }
}

/* 手机端：VAD 开关与灵敏度选择器触控高度补齐到 40px（基线审计：原 34px） */
@media (max-width: 767px) {
  .vad-toggle__switch {
    min-height: 40px;
    padding: 6px 0;
  }

  .vad-toggle__switch input {
    width: 22px;
    height: 22px;
  }

  .vad-toggle__select {
    flex: 1 1 150px;
    min-height: 40px;
  }
}

.hint {
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
  text-align: center;
  text-wrap: balance;
}

.preview {
  display: flex;
  flex-direction: column;
  gap: 10px;

  &__label {
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--c-text-sub);
  }

  &__audio {
    width: 100%;
    height: 54px;
  }
}

.alert {
  padding: 18px 22px;
  font-size: var(--fs-body);
  font-weight: 600;
  border-radius: var(--radius-sm);
  border: 1px solid transparent;

  &--error {
    color: var(--c-danger-dark);
    background-color: var(--c-danger-soft);
    border-color: rgba(154, 59, 48, 0.4);
  }

  &--info {
    color: var(--c-primary-dark);
    background-color: var(--c-primary-soft);
    border-color: rgba(138, 106, 59, 0.35);
  }
}

/* ============================================================
   大屏变体：深色控制坞内的紧凑录音控件
   ============================================================ */
.stage-rec {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;

  &__row {
    display: flex;
    align-items: center;
    gap: 20px;
  }

  &__info {
    display: flex;
    flex-direction: column;
    gap: 2px;
    align-items: flex-start;
  }

  &__state {
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--stage-text);

    &.is-recording { color: #ffb4b4; }
    &.is-processing { color: var(--stage-primary); }
  }

  &__time {
    font-family: var(--font-num);
    font-size: 26px;
    font-weight: 600;
    letter-spacing: 2px;
    color: var(--stage-text);
  }

  &__hint {
    font-size: 15px;
    color: var(--stage-text-sub);
  }

  &__note {
    font-size: 15px;
    font-weight: 600;
    color: var(--stage-primary);
  }

  &__progress {
    position: relative;
    display: block;
    width: 220px;
    height: 6px;
    overflow: hidden;
    background-color: rgba(91, 141, 255, 0.18);
    border-radius: var(--radius-pill);
  }

  &__progress-bar {
    position: absolute;
    inset: 0 auto 0 0;
    width: 38%;
    background-image: linear-gradient(90deg, transparent, var(--stage-primary), transparent);
    border-radius: var(--radius-pill);
    animation: progressSlide 1.25s var(--ease) infinite;
  }

  &__error {
    max-width: 420px;
    padding: 10px 16px;
    font-size: 15px;
    font-weight: 600;
    color: #ffb4b4;
    text-align: center;
    background-color: rgba(224, 101, 90, 0.16);
    border: 1px solid rgba(224, 101, 90, 0.5);
    border-radius: var(--radius-sm);
  }

  &__retry {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    min-height: 48px;
    padding: 0 20px;
    font-family: inherit;
    font-size: var(--fs-small);
    font-weight: 600;
    color: var(--stage-primary);
    background-color: transparent;
    border: 1px solid var(--stage-primary);
    border-radius: var(--radius-sm);
    cursor: pointer;
  }
}

/* 大屏麦克风按钮：圆形大触控目标 + 录音涟漪 */
.mic {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 104px;
  height: 104px;
  color: var(--stage-bg);
  background-color: var(--stage-primary);
  border: 1px solid var(--stage-primary-dark);
  border-radius: 50%;
  cursor: pointer;
  box-shadow: 0 10px 30px rgba(91, 141, 255, 0.26);
  transition: transform 0.12s ease, box-shadow 0.2s ease;

  &__icon {
    width: 42px;
    height: 42px;
    z-index: 1;
    fill: currentColor;

    svg {
      display: block;
      width: 100%;
      height: 100%;
    }
  }

  &__ring {
    position: absolute;
    inset: -1px;
    border-radius: 50%;
    border: 2px solid var(--stage-live);
    opacity: 0;
  }

  &:hover:not(:disabled) {
    transform: translateY(-2px);
  }

  &:active:not(:disabled) {
    transform: translateY(1px);
  }

  &:disabled {
    opacity: 0.45;
    cursor: not-allowed;
    filter: grayscale(0.3);
  }

  &--rec {
    color: #fff;
    background-color: var(--stage-live);
    border-color: #b4463d;
    box-shadow: 0 10px 34px rgba(224, 101, 90, 0.42);

    .mic__ring {
      animation: pulseRing 1.5s ease-out infinite;
    }
  }

  &--busy {
    background-color: var(--stage-primary-dark);

    .mic__ring {
      animation: pulseRing 1.5s ease-out infinite;
    }
  }
}
</style>