/**
 * 录音 + 音频重采样工具
 *
 * 背景：浏览器 MediaRecorder 录制出来的是 WebM/Opus（或 mp4/aac）格式，
 * 而百度「短语音识别标准版」只接收 16kHz / 单声道 / 16bit 的 WAV(PCM)。
 * 因此录音结束后需要：
 *   1. 用 AudioContext.decodeAudioData 解码录音数据
 *   2. 用 OfflineAudioContext 重采样到 16kHz、下混为单声道
 *   3. 手动写入 WAV 文件头，编码为 16bit PCM
 *
 * 这个流程也正是毕业设计「音频格式适配」的关键实现点。
 */

/** 目标采样率：百度短语音识别要求 16kHz */
const TARGET_SAMPLE_RATE = 16000

/** 单段录音最大时长（毫秒），避免文件超过后端 10MB 上限 */
export const MAX_RECORD_MS = 60 * 1000

/**
 * 选择浏览器支持的录音 mimeType，兼容性从高到低尝试。
 * @returns {string | undefined} 不指定时返回 undefined，交给浏览器默认
 */
function pickMimeType () {
  const candidates = [
    'audio/webm;codecs=opus',
    'audio/webm',
    'audio/ogg;codecs=opus',
    'audio/mp4'
  ]
  if (typeof MediaRecorder === 'undefined' || !MediaRecorder.isTypeSupported) {
    return undefined
  }
  return candidates.find((t) => MediaRecorder.isTypeSupported(t))
}

/**
 * 录音器：封装 MediaRecorder 的启停，暴露一个 Promise 化的 stop()。
 */
export class WavRecorder {
  constructor () {
    this.stream = null
    this.mediaRecorder = null
    this.chunks = []
    this._timer = null
  }

  /** 当前是否正在录音 */
  get recording () {
    return this.mediaRecorder != null && this.mediaRecorder.state === 'recording'
  }

  /**
   * 开始录音，成功 resolve 后即可调用 stop()。
   * 超过 MAX_RECORD_MS 会自动停止并回调 onAutoStop。
   * @param {() => void} [onAutoStop] 到达上限自动停止时的回调
   */
  async start (onAutoStop) {
    if (this.recording) return

    // 请求麦克风权限；开启回声消除与降噪，尽量贴近「安静环境下的近距离说话」
    this.stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        channelCount: 1,
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true
      }
    })

    const mimeType = pickMimeType()
    this.mediaRecorder = new MediaRecorder(this.stream, mimeType ? { mimeType } : undefined)
    this.chunks = []

    this.mediaRecorder.ondataavailable = (e) => {
      if (e.data && e.data.size > 0) this.chunks.push(e.data)
    }

    await new Promise((resolve, reject) => {
      this.mediaRecorder.onerror = (e) => reject(e.error || new Error('录音失败'))
      this.mediaRecorder.onstart = () => resolve()
      this.mediaRecorder.start()
    })

    // 时长保护
    this._timer = window.setTimeout(() => {
      if (this.recording && typeof onAutoStop === 'function') onAutoStop()
    }, MAX_RECORD_MS)
  }

  /**
   * 停止录音，返回原始音频 Blob（WebM 等）。
   * @returns {Promise<Blob>}
   */
  stop () {
    return new Promise((resolve) => {
      if (!this.mediaRecorder) {
        resolve(new Blob([], { type: 'audio/webm' }))
        return
      }
      this.mediaRecorder.onstop = () => {
        const blob = new Blob(this.chunks, { type: this.mediaRecorder.mimeType || 'audio/webm' })
        this._release()
        resolve(blob)
      }
      this.mediaRecorder.stop()
    })
  }

  /** 释放麦克风与定时器，防止录音轨道一直占用设备 */
  _release () {
    if (this._timer) {
      window.clearTimeout(this._timer)
      this._timer = null
    }
    if (this.stream) {
      this.stream.getTracks().forEach((t) => t.stop())
      this.stream = null
    }
    this.mediaRecorder = null
  }
}

/**
 * 把任意浏览器录音 Blob 转成 16kHz / 单声道 / 16bit 的 WAV Blob。
 * @param {Blob} blob MediaRecorder 产出的音频 Blob
 * @returns {Promise<Blob>} audio/wav
 */
export async function blobToWav (blob) {
  const arrayBuffer = await blob.arrayBuffer()

  // 1. 先解码成原始 PCM 数据
  const decodeCtx = new (window.AudioContext || window.webkitAudioContext)()
  let decoded
  try {
    decoded = await decodeCtx.decodeAudioData(arrayBuffer)
  } finally {
    await decodeCtx.close()
  }

  // 2. 用 OfflineAudioContext 重采样到 16kHz 并下混为单声道
  const targetLength = Math.max(1, Math.ceil(decoded.duration * TARGET_SAMPLE_RATE))
  const offlineCtx = new OfflineAudioContext(1, targetLength, TARGET_SAMPLE_RATE)
  const source = offlineCtx.createBufferSource()
  source.buffer = decoded
  source.connect(offlineCtx.destination)
  source.start()
  const rendered = await offlineCtx.startRendering()

  // 3. 编码为 WAV
  return encodeWav(rendered.getChannelData(0), TARGET_SAMPLE_RATE)
}

/**
 * 把 [-1, 1] 的浮点采样编码为 16bit 单声道 WAV。
 * @param {Float32Array} samples
 * @param {number} sampleRate
 * @returns {Blob}
 */
export function encodeWav (samples, sampleRate) {
  const bytesPerSample = 2
  const dataSize = samples.length * bytesPerSample
  const buffer = new ArrayBuffer(44 + dataSize)
  const view = new DataView(buffer)

  writeAscii(view, 0, 'RIFF')
  view.setUint32(4, 36 + dataSize, true) // 文件长度 - 8
  writeAscii(view, 8, 'WAVE')

  writeAscii(view, 12, 'fmt ')
  view.setUint32(16, 16, true) // fmt 块长度
  view.setUint16(20, 1, true) // 1 = PCM
  view.setUint16(22, 1, true) // 单声道
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, sampleRate * bytesPerSample, true) // 字节率
  view.setUint16(32, bytesPerSample, true) // 块对齐
  view.setUint16(34, 16, true) // 位深

  writeAscii(view, 36, 'data')
  view.setUint32(40, dataSize, true)

  let offset = 44
  for (let i = 0; i < samples.length; i += 1, offset += 2) {
    const s = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(offset, s < 0 ? s * 0x8000 : s * 0x7fff, true)
  }

  return new Blob([view], { type: 'audio/wav' })
}

/**
 * 在 DataView 指定偏移处写入 ASCII 字符串（用于 WAV 的块标识）。
 */
function writeAscii (view, offset, str) {
  for (let i = 0; i < str.length; i += 1) {
    view.setUint8(offset + i, str.charCodeAt(i))
  }
}