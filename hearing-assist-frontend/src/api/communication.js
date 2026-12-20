import axios from 'axios'

/**
 * 后端接口封装。
 *
 * 开发环境下 baseURL 用相对路径 '/api'，由 vite.config.js 的 proxy 转发到
 * http://localhost:8080，避免浏览器跨域限制。
 *
 * 稳定性设计（阶段四）：
 *   后端最慢的一条链路是「ASR(≤15s) + 大模型(≤20s×2 次尝试)」，
 *   因此超时时间设为 65s，比后端最坏耗时留出余量，避免「后端其实成功了、
 *   前端却先超时」造成的重复提交与结果丢失。
 *   所有失败统一包装为 ApiError，携带 retryable 标记，供自动重试判断。
 *
 * 身份说明：记录归属由后端 HttpSession 决定，前端不再传递 userId——
 * 前端传的 userId 只是可被篡改的提示，无法作为权限依据。
 */

/** 单次请求超时：65 秒（需覆盖后端 ASR + 一次大模型重试的最坏耗时） */
const REQUEST_TIMEOUT_MS = 65000

/** 默认自动重试的总尝试次数 */
const DEFAULT_MAX_ATTEMPTS = 3

const http = axios.create({
  baseURL: '/api',
  timeout: REQUEST_TIMEOUT_MS
})

/**
 * 统一的接口错误类型。
 * retryable=true 表示属于超时/网络/服务端瞬时故障，值得自动重试；
 * retryable=false 表示业务性失败（如识别不出内容、服务未授权），重试没有意义。
 */
export class ApiError extends Error {
  constructor (message, { retryable = false, reason = '' } = {}) {
    super(message)
    this.name = 'ApiError'
    this.retryable = retryable
    this.reason = reason
  }
}

/**
 * 上传音频并获取「识别文本 + 结构化摘要」。
 * @param {Blob} wavBlob 16k/单声道/16bit 的 WAV 音频
 * @returns {Promise<{recordId:number, transcript:string, summaryJson:string}>}
 * @throws {ApiError}
 */
export async function uploadAudio (wavBlob, options = {}) {
  const form = new FormData()
  form.append('file', wavBlob, `record_${Date.now()}.wav`)
  // M4 识别语种 / M1 场景：随音频一并提交，后端据此选择 ASR 模型与会话场景
  if (options.language) form.append('language', options.language)
  if (options.scene) form.append('scene', options.scene)
  // 拾音方式：near 贴近说话 / far 手机放桌上（远场识别模型）
  if (options.pickup) form.append('pickup', options.pickup)

  let data
  try {
    ;({ data } = await http.post('/communication/upload', form))
  } catch (e) {
    throw toApiError(e, '上传失败')
  }

  if (data.code !== 0) {
    const detail = data.data || {}
    throw new ApiError(data.msg || '识别失败', {
      retryable: detail.retryable === true,
      reason: detail.reason || ''
    })
  }
  return data.data
}

/**
 * 带自动重试的上传：仅对可重试错误做指数退避重试（1s、2s）。
 * 业务性失败（retryable=false）立即抛出，不浪费用户时间。
 *
 * @param {Blob} wavBlob
 * @param {{maxAttempts?:number, onAttempt?:(attempt:number,total:number)=>void}} [options]
 * @returns {Promise<object>}
 */
export async function uploadAudioWithRetry (wavBlob, options = {}) {
  const {
    maxAttempts = DEFAULT_MAX_ATTEMPTS,
    onAttempt,
    language,
    scene,
    pickup
  } = options

  let lastError = null
  for (let attempt = 1; attempt <= maxAttempts; attempt += 1) {
    if (typeof onAttempt === 'function') onAttempt(attempt, maxAttempts)
    try {
      return await uploadAudio(wavBlob, { language, scene, pickup })
    } catch (e) {
      lastError = e
      const canRetry = e instanceof ApiError ? e.retryable : false
      if (!canRetry || attempt >= maxAttempts) break
      await delay(attempt * 1000)
    }
  }
  throw lastError
}

/**
 * 查询当前登录用户的历史沟通记录（后端已按时间倒序返回），可按关键词筛选（板块三 · 搜索记录）。
 * @param {string} [keyword] 关键词，命中转写文本或摘要即返回
 * @returns {Promise<Array>}
 * @throws {ApiError}
 */
export async function fetchHistory (keyword = '') {
  const params = {}
  if (keyword) params.keyword = keyword
  let data
  try {
    ;({ data } = await http.get('/communication/history', { params }))
  } catch (e) {
    throw toApiError(e, '历史记录加载失败')
  }

  if (data.code !== 0) {
    throw new ApiError(data.msg || '查询历史失败', { retryable: true, reason: 'BIZ' })
  }
  return data.data || []
}

/**
 * 删除自己的一条沟通记录（板块三 · 删除记录）。
 * @param {number} recordId
 * @throws {ApiError}
 */
export async function deleteRecord (recordId) {
  let data
  try {
    ;({ data } = await http.delete(`/communication/record/${recordId}`))
  } catch (e) {
    throw toApiError(e, '删除失败')
  }

  if (data.code !== 0) {
    throw new ApiError(data.msg || '删除失败', { retryable: false, reason: 'BIZ' })
  }
  return true
}

/**
 * F2 一键确认闭环：记录对方对要点的当面确认结果。
 * @param {number} recordId
 * @param {'YES'|'NO'|'PARTIAL'} result
 * @returns {Promise<{id:number, confirmResult:string, confirmedAt:string}>}
 * @throws {ApiError}
 */
export async function confirmRecord (recordId, result) {
  let data
  try {
    ;({ data } = await http.post(`/communication/record/${recordId}/confirm`, { result }))
  } catch (e) {
    throw toApiError(e, '确认失败')
  }
  if (data.code !== 0) {
    throw new ApiError(data.msg || '确认失败', { retryable: false, reason: 'BIZ' })
  }
  return data.data
}

/**
 * 把 axios 异常翻译成带 retryable 标记的 ApiError。
 */
export function toApiError (e, prefix) {
  if (axios.isCancel(e)) {
    return new ApiError('请求已取消', { retryable: false, reason: 'CANCELED' })
  }
  // 超时（axios 用 ECONNABORTED 表示超时）
  if (e.code === 'ECONNABORTED' || /timeout/i.test(e.message || '')) {
    return new ApiError(`${prefix}：请求超时，请重试`, { retryable: true, reason: 'TIMEOUT' })
  }
  if (!e.response) {
    return new ApiError(`${prefix}：无法连接后端服务，请确认服务已启动`, {
      retryable: true,
      reason: 'NETWORK'
    })
  }
  const status = e.response.status
  if (status >= 500) {
    return new ApiError(`${prefix}：后端服务异常（${status}），请稍后重试`, {
      retryable: true,
      reason: 'UPSTREAM'
    })
  }
  return new ApiError(`${prefix}：请求被拒绝（${status}）`, {
    retryable: false,
    reason: `HTTP_${status}`
  })
}

function delay (ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}