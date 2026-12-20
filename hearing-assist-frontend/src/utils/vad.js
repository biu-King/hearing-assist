/**
 * VAD（Voice Activity Detection，语音活动检测）工具（M5）。
 *
 * 原理：用 AnalyserNode 实时计算输入音频的 RMS 能量，
 * 当"有声时长 ≥ MIN_SPEECH_MS"且"静音持续 ≥ SILENCE_MS"时，
 * 判定本段说话结束，回调业务层切段上传；随后自动开始下一段。
 *
 * 【为什么要自动校准底噪】
 * 固定阈值在安静房间里没问题，可这套工具真正被使用的场景是
 * 诊室、银行柜台、政务大厅——背景噪声本来就大：
 *   · 阈值偏低 → 空调声、人声被当成说话，误触发切段，一句话被切成好几截；
 *   · 阈值偏高 → 说话人声音稍轻就没被检出，整轮直接丢掉。
 * 两种错误在现场都很难受，而用户事先并不知道现场有多吵。
 *
 * 做法：持续估计当前环境的噪声底噪（用滑动窗口的低分位数，
 * 语音片段不会污染这个估计值），再据此抬高判定阈值：
 *   实际阈值 = 灵敏度基准阈值 与 底噪×2.5 两者中的较大者，
 * 并以上限封顶，保证不会把灵敏度调到失效。
 * 安静环境下底噪很低，实际阈值仍等于基准阈值——原有行为完全不变。
 */

/** 有声最短时长：短于此不切段，避免一口气被切成多段 */
const MIN_SPEECH_MS = 800
/** 静音持续阈值：超过即认为本句说完 */
const SILENCE_MS = 1200

/** 灵敏度档位对应的能量阈值（RMS 归一化到 0-1） */
const SENSITIVITY_THRESHOLD = {
  low: 0.055,    // 低灵敏度：安静环境，需较大声音
  medium: 0.035, // 中：默认
  high: 0.018    // 高：嘈杂环境或小声说话，容易误触发
}

/** 噪声底噪与判定阈值的倍数：底噪高于此比例才算「有人在说话」 */
const NOISE_MULTIPLIER = 2.5

/** 阈值相对基准值的上限倍数：噪声再大也不能把阈值抬到永远检测不到语音 */
const MAX_THRESHOLD_MULTIPLIER = 3

/** 底噪估计窗口长度（帧）：约 3 秒，够反映当前环境又不至于跟得太慢 */
const NOISE_WINDOW_FRAMES = 180

/** 底噪取窗口内的低分位数：这个位置不会被说话声抬高 */
const NOISE_PERCENTILE = 0.1

/** 每隔几帧重算一次底噪：约 10Hz，够快也够省 */
const NOISE_RECALC_EVERY = 6

export class VadDetector {
  /**
   * @param {MediaStream} stream 麦克风音轨
   * @param {{sensitivity?:string, onSegmentEnd?:Function}} [options]
   */
  constructor (stream, options = {}) {
    this.stream = stream
    this.sensitivity = options.sensitivity || 'medium'
    this.onSegmentEnd = options.onSegmentEnd || (() => {})
    this.ctx = null
    this.analyser = null
    this.rafId = null
    this.running = false
    this.speechStartedAt = 0
    this.silenceStartedAt = 0
    this.lastLevel = 0
    /** 当前环境的噪声底噪估计值 */
    this.noiseFloor = 0
    /** 当前实际使用的判定阈值 */
    this.effectiveThreshold = SENSITIVITY_THRESHOLD[this.sensitivity] || SENSITIVITY_THRESHOLD.medium
    /** 底噪估计用的滑动窗口 */
    this.noiseWindow = []
    /** 距上次重算底噪已过的帧数 */
    this.framesSinceNoiseCalc = 0
  }

  /** 启动检测；在录音开始后调用 */
  start () {
    if (this.running) return
    const AudioCtx = window.AudioContext || window.webkitAudioContext
    this.ctx = new AudioCtx()
    const source = this.ctx.createMediaStreamSource(this.stream)
    this.analyser = this.ctx.createAnalyser()
    this.analyser.fftSize = 1024
    source.connect(this.analyser)
    this.buffer = new Float32Array(this.analyser.fftSize)
    this.running = true
    this.speechStartedAt = 0
    this.silenceStartedAt = 0
    this.noiseWindow = []
    this.noiseFloor = 0
    this.framesSinceNoiseCalc = 0
    this.effectiveThreshold = this.baseThreshold()
    this._loop()
  }

  /** 停止检测并释放音频上下文 */
  async stop () {
    this.running = false
    if (this.rafId) cancelAnimationFrame(this.rafId)
    this.rafId = null
    if (this.ctx && this.ctx.state !== 'closed') {
      try { await this.ctx.close() } catch (e) { /* 忽略关闭异常 */ }
    }
    this.ctx = null
  }

  /** 当前能量等级（0-1），供界面画声波用 */
  get level () { return this.lastLevel }

  /**
   * 当前环境噪声底噪估计值（0-1）。
   * 界面用它提示「已自动适配环境噪声」。
   */
  get noise () { return this.noiseFloor }

  /** 噪声是否正在把判定阈值抬高（抬高说明当前环境比较吵） */
  get noiseAdjusted () {
    return this.effectiveThreshold > this.baseThreshold() * 1.001
  }

  /** 动态切换灵敏度 */
  setSensitivity (level) {
    if (SENSITIVITY_THRESHOLD[level]) {
      this.sensitivity = level
      this.effectiveThreshold = this.computeThreshold()
    }
  }

  /** 当前灵敏度对应的基准阈值 */
  baseThreshold () {
    return SENSITIVITY_THRESHOLD[this.sensitivity] || SENSITIVITY_THRESHOLD.medium
  }

  /**
   * 综合基准阈值与环境底噪，算出实际判定阈值。
   *
   * 规则：实际阈值 = max(基准阈值, 底噪 × NOISE_MULTIPLIER)，且不超过基准的 3 倍。
   */
  computeThreshold () {
    const base = this.baseThreshold()
    const raised = this.noiseFloor * NOISE_MULTIPLIER
    const threshold = Math.max(base, raised)
    return Math.min(threshold, base * MAX_THRESHOLD_MULTIPLIER)
  }

  /**
   * 更新噪声底噪估计。
   *
   * 取滑动窗口的低分位数而不是平均值：窗口里混着说话声时，
   * 低分位数仍代表背景噪声（说话只占少数帧），平均值则会被带跑。
   */
  _updateNoiseFloor (rms) {
    this.noiseWindow.push(rms)
    if (this.noiseWindow.length > NOISE_WINDOW_FRAMES) this.noiseWindow.shift()
    this.framesSinceNoiseCalc += 1
    if (this.framesSinceNoiseCalc < NOISE_RECALC_EVERY) return
    this.framesSinceNoiseCalc = 0
    if (this.noiseWindow.length < 10) return
    const sorted = this.noiseWindow.slice().sort((a, b) => a - b)
    const idx = Math.min(sorted.length - 1, Math.floor(sorted.length * NOISE_PERCENTILE))
    this.noiseFloor = sorted[idx]
    this.effectiveThreshold = this.computeThreshold()
  }

  _loop () {
    if (!this.running) return
    this.analyser.getFloatTimeDomainData(this.buffer)
    let sum = 0
    for (let i = 0; i < this.buffer.length; i += 1) sum += this.buffer[i] * this.buffer[i]
    const rms = Math.sqrt(sum / this.buffer.length)
    this.lastLevel = rms

    // 先更新底噪，再用（可能已抬高的）阈值判断本帧是否算说话
    this._updateNoiseFloor(rms)
    const threshold = this.effectiveThreshold
    const now = performance.now()

    if (rms >= threshold) {
      // 检测到声音
      if (!this.speechStartedAt) {
        this.speechStartedAt = now
        this.silenceStartedAt = 0
      } else if (this.silenceStartedAt) {
        // 说话过程中的短暂停顿：清除静音计时，不切段
        this.silenceStartedAt = 0
      }
    } else if (this.speechStartedAt) {
      // 检测到静音
      if (!this.silenceStartedAt) this.silenceStartedAt = now
      const speechDuration = this.silenceStartedAt - this.speechStartedAt
      const silenceDuration = now - this.silenceStartedAt
      if (speechDuration >= MIN_SPEECH_MS && silenceDuration >= SILENCE_MS) {
        // 满足条件：本段结束
        this.speechStartedAt = 0
        this.silenceStartedAt = 0
        this.onSegmentEnd()
      }
    }

    this.rafId = requestAnimationFrame(() => this._loop())
  }
}
