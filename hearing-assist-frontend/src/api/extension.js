import axios from 'axios'

/**
 * 扩展功能接口封装：M1 会话 / M2 词库 / M3 原文二次确认 / M6 后端 TTS。
 * 与 communication.js 共用同源 baseURL 与错误语义。
 */
const http = axios.create({ baseURL: '/api', timeout: 30000 })

async function request (method, url, payload) {
  let data
  try {
    ;({ data } = await http({ method, url, data: payload }))
  } catch (e) {
    throw new Error(`${e.response?.data?.msg || e.message || '请求失败'}`)
  }
  if (data && data.code === 1) throw new Error(data.msg || '操作失败')
  return data ? data.data : null
}

// ==================== M1 会话 ====================

/** 取得或新建当前用户的进行中会话 */
export function currentConversation (scene) {
  return http.get('/ext/conversation/current', { params: scene ? { scene } : {} }).then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

/** 查询会话列表 */
export function listConversations () {
  return http.get('/ext/conversation/list').then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

/**
 * 查询某会话的沟通记录。
 * @param {number} id 会话 ID
 * @param {number} [afterId] 已有记录的最大 ID；传入时只返回更新的记录
 */
export function conversationRecords (id, afterId) {
  return http.get(`/ext/conversation/${id}/records`, { params: afterId ? { afterId } : {} }).then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

/** 结束会话并生成三段式摘要 */
export function closeConversation (id) {
  return request('post', `/ext/conversation/${id}/close`)
}

/**
 * 沟通教练建议（差异化核心能力）。
 *
 * 与 closeConversation 互补：结束会话回答「刚才聊了什么」，
 * 教练回答「接下来该问什么、哪些事项还没落实、哪些数字要再核一遍」。
 * 用户不必为了拿建议而提前结束会话。
 *
 * @param {number} conversationId 会话 ID
 * @param {string} scene 当前场景
 * @returns {Promise<{conversationId:number, coachJson:string}>}
 */
export function fetchCoach (conversationId, scene) {
  return request('post', '/ext/coach', { conversationId, scene })
}

/**
 * 电话沟通护航（循证 P0-2 创新）。
 *
 * 浏览器拿不到蜂窝通话音频，只覆盖「拨打前预演」与「挂机后整理」：
 * @param {'prep'|'extract'} stage
 * @param {{goal?:string, context?:string, notes?:string}} payload
 * @returns {Promise<{stage:string, resultJson:string}>} resultJson 需调用方 JSON.parse
 */
export function fetchCallEscort (stage, payload = {}) {
  return request('post', '/ext/call-escort', { stage, ...payload })
}

// ==================== F7 课堂学习护航 ====================

/**
 * 把课堂/讲座/网课转写或粘贴笔记结构化为可复习资产。
 *
 * @param {{text:string, title?:string}} payload
 * @returns {Promise<{stage?:string, resultJson:string}>} resultJson 需调用方 JSON.parse
 */
export async function fetchStudyNotes (payload = {}) {
  // 长课堂文本的结构化耗时高于普通接口，单独放宽到 60s；失败由组件保留原文
  const { data } = await http.post('/ext/study-notes', payload, { timeout: 60000 })
  if (data.code !== 0) throw new Error(data.msg || '学习笔记生成失败')
  return data.data
}

/**
 * 课堂学习护航二期：就当前课堂原文追问。
 *
 * @param {{text:string, question:string}} payload
 * @returns {Promise<{resultJson:string}>} resultJson 需调用方 JSON.parse；
 *   契约 {answer, quotes:string[], _degraded, _degradedReason?}
 */
export async function fetchStudyAsk (payload = {}) {
  const { data } = await http.post('/ext/study-ask', payload, { timeout: 45000 })
  if (data.code !== 0) throw new Error(data.msg || '提问失败')
  return data.data
}

// ==================== V4.5 拍照读药 / 面对面翻译 ====================

/**
 * 拍照读药 / 读单据：上传压缩后的图片 data URL，返回结构化解读。
 * 视觉模型较慢，超时放宽到 90s；后端在模型不可用时仍返回 code=0，
 * resultJson 内带 _degraded=true，由组件展示降级提示与重试。
 *
 * @param {{image:string, kind?:'medicine'|'receipt'|'document', hint?:string}} payload
 * @returns {Promise<{resultJson:string}>} resultJson 需调用方 JSON.parse
 */
export async function fetchVisionRead (payload = {}) {
  const { data } = await http.post('/ext/vision-read', payload, { timeout: 90000 })
  if (data.code !== 0) throw new Error(data.msg || '图片识别失败')
  return data.data
}

/**
 * 面对面翻译：单句/短段互译，结果可直接朗读。
 *
 * @param {{text:string, source?:string, target?:string}} payload
 * @returns {Promise<{resultJson:string}>} 契约
 *   {original,translated,sourceLang,targetLang,_degraded?,_degradedReason?}
 */
export async function fetchTranslate (payload = {}) {
  const { data } = await http.post('/ext/translate', payload, { timeout: 30000 })
  if (data.code !== 0) throw new Error(data.msg || '翻译失败')
  return data.data
}

// ==================== 使用声明（第三方与模型披露） ====================

/**
 * 取得「使用声明」需要的第三方与模型信息。
 *
 * 不写死文案的原因：使用声明是对用户的承诺——
 * 说文字发给了哪个模型，就得真的是那个模型。
 * 后台换了模型配置时，这里跟着变，声明才不会变成一句假话。
 *
 * @returns {Promise<{speechProvider:string, llmProviders:string[], models:Array<{provider:string, model:string, primary:boolean}>}>}
 */
export function fetchDisclosure () {
  return http.get('/ext/disclosure').then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

// ==================== F1 表达预测 ====================

/**
 * 请求服务端补充候选（上文 + 模型）。
 *
 * 前端本地句式会先同步出候选，这个接口只做「补几条更好的」，
 * 所以超时设得很短：模型来不及就放弃，绝不让输入体验等网络。
 *
 * @param {string} text 输入框已有文字
 * @param {string} [scene] 场景 key
 * @param {number|null} [conversationId] 当前会话 ID
 * @returns {Promise<{candidates:Array<{text:string, source:string, score:number}>, degraded:boolean}>}
 */
export async function fetchSuggest (text, scene, conversationId) {
  const { data } = await http.post('/ext/suggest', { text, scene, conversationId }, { timeout: 8000 })
  if (data.code !== 0) throw new Error(data.msg || '预测失败')
  return data.data || { candidates: [], degraded: true }
}

/**
 * 上报表达预测的采用/忽略。
 *
 * 调用方不需要等待结果：个性化排序是「下次更准」，不是「这次必须成功」，
 * 失败也不应影响输入与朗读。
 *
 * @param {{text:string, candidate:string, action:'adopt'|'ignore', scene?:string}} payload
 */
export function sendSuggestFeedback (payload) {
  return http.post('/ext/suggest/feedback', payload, { timeout: 4000 })
}

// ==================== F3 紧急沟通卡 ====================

/**
 * 读取服务端的紧急沟通卡。
 * 前端始终先读 localStorage，这个接口只负责「换设备也能拿到」。
 *
 * @returns {Promise<{contentJson:string, updatedAt:string}>}
 */
export function fetchEmergencyCard () {
  return http.get('/ext/emergency-card').then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

/**
 * 保存紧急沟通卡。
 * @param {string} contentJson 卡片内容 JSON 字符串
 */
export function saveEmergencyCard (contentJson) {
  return request('post', '/ext/emergency-card', { contentJson })
}

/**
 * F4 沟通结果分享卡：取会话要点纯文本，前端再画成图片。
 * @param {number} conversationId
 * @returns {Promise<{conversationId:number, text:string}>}
 */
export function fetchShareCard (conversationId) {
  return http.get(`/ext/conversation/${conversationId}/share-card`).then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

// ==================== M2 词库 ====================

export function listTerms () {
  return http.get('/ext/terms').then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

export function addTerm (payload) {
  return request('post', '/ext/terms', payload)
}

export function deleteTerm (id) {
  return request('delete', `/ext/terms/${id}`)
}

// ==================== M3 原文二次确认 ====================

/**
 * 二次确认后查看原文。
 *
 * 为什么多一次请求：读原文不再靠一个前端写死的 confirm=true，
 * 而是由服务端签发一次性令牌（绑定用户与记录、两分钟有效、用过即废）。
 * 单独申请令牌这一动作，服务端才有据可查「谁在什么时候申请看过原文」。
 *
 * @param {number} recordId 记录 ID
 * @returns {Promise<string>} 原始文本
 */
export async function revealRaw (recordId) {
  const issued = await http.post(`/ext/record/${recordId}/confirm-token`, {}).then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
  if (!issued || !issued.token) throw new Error('确认已失效，请重新点击查看原文')
  const r = await http.get(`/ext/record/${recordId}/raw`, { params: { token: issued.token } })
  if (r.data.code !== 0) throw new Error(r.data.msg)
  return r.data.data
}

// ==================== 大模型可用性自检 ====================

/**
 * 查询大模型服务可用性。
 * 用于在界面上明确区分「智能摘要已就绪」与「已降级为规则抽取」，
 * 避免用户面对空白摘要却不知道原因。
 * @param {boolean} force 是否强制重新探测（绕过 5 分钟缓存）
 * @returns {Promise<{available:boolean, model:string, provider:string, reason:string, errorCode:?string}>}
 */
export function fetchLLMHealth (force = false) {
  return http.get('/ext/llm/health', { params: force ? { force: true } : {} }).then((r) => {
    if (r.data.code !== 0) throw new Error(r.data.msg)
    return r.data.data
  })
}

// ==================== M6 后端 TTS ====================

/**
 * 调用后端 TTS 合成语音，返回音频 Blob 供 <audio> 播放。
 * @param {string} text 要朗读的文字
 * @param {{voice?:string, speed?:string}} opts 音色与语速
 * @returns {Promise<{blob:Blob, url:string, fromCache:boolean}>}
 */
export async function synthesizeSpeech (text, opts = {}) {
  const { data } = await http.post('/ext/tts', {
    text,
    voice: opts.voice || 'female',
    speed: opts.speed || 'normal'
  }, { responseType: 'blob', timeout: 30000 })
  // 防御：后端可能返回 200 但 0 字节的音频，此时应抛错让 speakSmart 回退原生朗读
  if (!data || data.size === 0) {
    throw new Error('语音合成服务返回空音频')
  }
  const blob = new Blob([data], { type: 'audio/mpeg' })
  return {
    blob,
    url: URL.createObjectURL(blob),
    fromCache: false
  }
}
