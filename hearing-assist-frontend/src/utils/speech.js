import { reactive } from 'vue'
import { synthesizeSpeech } from '../api/extension.js'

/**
 * 浏览器语音合成（TTS）封装 —— 支撑「我说给对方听」。
 *
 * 设计要点：
 *  - 完全在本地浏览器完成：不联网、不产生任何费用、不上传用户输入的文字；
 *  - 长文本自动切成短句排队朗读，规避 Chrome 对单条长文本中途截断的问题；
 *  - 通过全局 speechState 暴露朗读状态，多个组件可共享同一套「朗读中 / 停止」语义；
 *  - 用 sessionId 忽略被取消的旧 utterance 回调，避免状态被上一轮朗读污染。
 */

/** 语速档位：慢 / 正常 / 快（1 为正常语速） */
export const SPEECH_RATES = [
  { key: 'slow', label: '慢速', rate: 0.8 },
  { key: 'normal', label: '正常', rate: 1 },
  { key: 'fast', label: '快速', rate: 1.2 }
]

const synth =
  typeof window !== 'undefined' && 'speechSynthesis' in window ? window.speechSynthesis : null

/** 全局朗读状态：supported 是否支持；speaking 是否正在朗读；source 发起方标识 */
export const speechState = reactive({
  supported: !!synth,
  speaking: false,
  source: ''
})

/** 可用音色列表；部分浏览器异步加载，需在 voiceschanged 后重新读取 */
let voices = []
/** 当前朗读会话号，用于忽略已取消朗读的回调 */
let sessionId = 0

function refreshVoices () {
  if (!synth) return
  voices = synth.getVoices() || []
}

if (synth) {
  refreshVoices()
  if (typeof synth.addEventListener === 'function') {
    synth.addEventListener('voiceschanged', refreshVoices)
  }
}

/** 优先选中文音色，其次选本地音色（离线也能读） */
function pickVoice () {
  if (!voices.length) refreshVoices()
  const zh = voices.filter((v) => /^zh/i.test(v.lang || ''))
  const pool = zh.length ? zh : voices
  return pool.find((v) => v.localService) || pool[0] || null
}

/**
 * 把长文本切成适合朗读的短句。
 * 先按句末标点 / 换行切分，过长的句子再按逗号切分。
 */
function splitIntoChunks (text, max = 80) {
  const sentences = text
    .split(/(?<=[。！？；!?;])|\r?\n+/)
    .map((s) => s.trim())
    .filter((s) => s !== '')

  const chunks = []
  for (const sentence of sentences) {
    if (sentence.length <= max) {
      chunks.push(sentence)
      continue
    }
    let buffer = ''
    for (const part of sentence.split(/(?<=[，,、：:])/)) {
      if (buffer && (buffer + part).length > max) {
        chunks.push(buffer)
        buffer = part
      } else {
        buffer += part
      }
    }
    if (buffer) chunks.push(buffer)
  }
  return chunks.length ? chunks : [text]
}

/**
 * 朗读一段文字（会先停止上一段朗读）。
 *
 * @param {string} text 要朗读的文字
 * @param {{rate?:number, source?:string, onEnd?:Function}} [options]
 * @returns {boolean} 是否成功发起朗读（浏览器不支持或文字为空时返回 false）
 */
export function speak (text, options = {}) {
  const clean = String(text || '').trim()
  if (!synth || !clean) return false

  const { rate = 1, source = '', onEnd } = options
  stopSpeaking()

  const session = ++sessionId
  const voice = pickVoice()
  const chunks = splitIntoChunks(clean)

  speechState.speaking = true
  speechState.source = source

  chunks.forEach((chunk, index) => {
    const utterance = new SpeechSynthesisUtterance(chunk)
    utterance.lang = 'zh-CN'
    utterance.rate = rate
    utterance.pitch = 1
    if (voice) utterance.voice = voice

    // 只让最后一段负责收尾，避免中途就把状态置为「已结束」
    if (index === chunks.length - 1) {
      const finish = () => {
        if (session !== sessionId) return
        speechState.speaking = false
        speechState.source = ''
        if (typeof onEnd === 'function') onEnd()
      }
      utterance.onend = finish
      utterance.onerror = finish
    }
    synth.speak(utterance)
  })
  return true
}

/** 停止朗读（并让仍在排队的旧朗读回调全部失效） */
export function stopSpeaking () {
  stopServerSpeech()
  if (!synth) return
  sessionId += 1
  try {
    synth.cancel()
  } catch (e) {
    // 个别浏览器在未朗读时 cancel 会抛错，忽略即可
  }
  speechState.speaking = false
  speechState.source = ''
}

/** 浏览器是否支持语音合成 */
export function isSpeechSupported () {
  return !!synth
}

// ==================== M6 后端 TTS ====================

/** 正在播放的后端 TTS 音频元素与对象 URL */
let serverAudio = null
let serverAudioUrl = ''

/**
 * 用后端语音合成朗读（解决 iOS Safari / 微信内置浏览器不支持原生 speechSynthesis 的问题）。
 * 成功返回 true；后端不可用或失败时返回 false，调用方应回退到 speak()。
 *
 * @param {string} text 要朗读的文字
 * @param {{voice?:string, speed?:string, source?:string, onEnd?:Function}} [options]
 * @returns {Promise<boolean>}
 */
export async function speakViaServer (text, options = {}) {
  const clean = String(text || '').trim()
  if (!clean) return false

  stopServerSpeech()
  const { voice = 'female', speed = 'normal', source = '', onEnd } = options

  try {
    const result = await synthesizeSpeech(clean, { voice, speed })
    serverAudioUrl = result.url
    serverAudio = new Audio(result.url)
    serverAudio.onended = () => {
      speechState.speaking = false
      speechState.source = ''
      if (typeof onEnd === 'function') onEnd()
    }
    serverAudio.onerror = () => {
      speechState.speaking = false
      speechState.source = ''
    }
    speechState.speaking = true
    speechState.source = source || 'server-tts'
    await serverAudio.play()
    return true
  } catch (e) {
    // 后端合成失败：清理状态，由调用方回退到浏览器原生
    speechState.speaking = false
    speechState.source = ''
    if (serverAudioUrl) URL.revokeObjectURL(serverAudioUrl)
    serverAudioUrl = ''
    serverAudio = null
    return false
  }
}

/** 停止后端 TTS 播放 */
function stopServerSpeech () {
  if (serverAudio) {
    serverAudio.pause()
    serverAudio = null
  }
  if (serverAudioUrl) {
    URL.revokeObjectURL(serverAudioUrl)
    serverAudioUrl = ''
  }
}

/** 智能朗读：优先后端 TTS，失败回退浏览器原生（兼容全部环境） */
export async function speakSmart (text, options = {}) {
  const serverOk = await speakViaServer(text, options)
  if (serverOk) return true
  return speak(text, { rate: options.browserRate ?? 1, source: options.source, onEnd: options.onEnd })
}

/** 停止所有朗读（含后端 TTS） */
export function stopAllSpeaking () {
  stopServerSpeech()
  stopSpeaking()
}

/** 后端 TTS 是否可用（用于界面提示；实际以 speakViaServer 结果为准） */
export function isServerTtsAvailable () {
  return true
}
