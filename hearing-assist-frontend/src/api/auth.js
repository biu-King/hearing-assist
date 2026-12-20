import axios from 'axios'
import { ApiError, toApiError } from './communication.js'

/**
 * 用户账号接口封装（阶段六 · 板块一）。
 *
 * 与 communication.js 同为 /api 前缀、复用其 ApiError 与错误翻译逻辑。
 * 登录态由后端 HttpSession 维护：前端只需在登录成功后正常发起请求，
 * 浏览器会因「同源」自动携带 JSESSIONID（开发经 vite proxy、生产同源部署）。
 */

/** 账号相关请求较快，超时设 15 秒 */
const REQUEST_TIMEOUT_MS = 15000

const http = axios.create({
  baseURL: '/api',
  timeout: REQUEST_TIMEOUT_MS
})

/**
 * 注册新用户。
 * @returns {Promise<{userId:number, username:string, createdAt:string}>}
 * @throws {ApiError}
 */
export async function register (username, password) {
  return await postData('/user/register', { username, password }, '注册失败')
}

/**
 * 登录。
 *
 * 返回值里的 mustChangePassword 为 true 时，表示当前账号仍在使用初始口令
 * （初始口令写在初始化脚本里，属于公开信息），必须先改密才能继续使用。
 *
 * @returns {Promise<{userId:number, username:string, createdAt:string, mustChangePassword:boolean}>}
 * @throws {ApiError}
 */
export async function login (username, password) {
  return await postData('/user/login', { username, password }, '登录失败')
}

/**
 * 查询当前登录用户信息（用于校验会话是否仍然有效）。
 * @returns {Promise<{userId:number, username:string, createdAt:string}>}
 * @throws {ApiError} 未登录时后端返回 code:1
 */
export async function fetchProfile () {
  return await getData('/user/profile', '获取个人信息失败')
}

/**
 * 修改密码。
 * @throws {ApiError}
 */
export async function changePassword (oldPassword, newPassword) {
  return await postData('/user/change-password', { oldPassword, newPassword }, '修改密码失败')
}

/**
 * 退出登录。后端销毁会话；即使请求失败，前端也应清除本地登录态，故此处不抛出异常。
 */
export async function logout () {
  try {
    await http.post('/user/logout')
  } catch (e) {
    // 忽略：本地登录态由调用方负责清理
  }
}

async function postData (url, body, prefix) {
  let data
  try {
    ;({ data } = await http.post(url, body))
  } catch (e) {
    throw toApiError(e, prefix)
  }
  return unwrap(data, prefix)
}

async function getData (url, prefix) {
  let data
  try {
    ;({ data } = await http.get(url))
  } catch (e) {
    throw toApiError(e, prefix)
  }
  return unwrap(data, prefix)
}

/** 拆解统一返回体 {code,msg,data}，非 0 视为业务失败 */
function unwrap (data, prefix) {
  if (!data || data.code !== 0) {
    throw new ApiError((data && data.msg) || prefix, { retryable: false, reason: 'BIZ' })
  }
  return data.data
}