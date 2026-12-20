import axios from 'axios'
import { ApiError, toApiError } from './communication.js'

/**
 * 管理员后台接口封装（板块六）。
 *
 * 与用户端接口共用 /api 前缀，但后端会话键为 adminId，与用户端 userId 完全隔离。
 * 同样依赖同源 Cookie 携带 JSESSIONID。
 */

/** 后台操作多为轻量查询，超时设 15 秒 */
const REQUEST_TIMEOUT_MS = 15000

const http = axios.create({
  baseURL: '/api',
  timeout: REQUEST_TIMEOUT_MS
})

/** 管理员登录 */
export async function adminLogin (username, password) {
  return await postData('/admin/login', { username, password }, '管理员登录失败')
}

/** 退出登录（后端销毁会话；失败也不影响前端清理本地态） */
export async function adminLogout () {
  try {
    await http.post('/admin/logout')
  } catch (e) {
    // 忽略
  }
}

/**
 * 管理员修改密码。
 *
 * 初始口令属于公开信息，登录后必须先换成自己的口令，
 * 否则后台的用户列表、全部记录、系统日志都处在默认口令的暴露之下。
 */
export async function adminChangePassword (oldPassword, newPassword) {
  return await postData('/admin/change-password', { oldPassword, newPassword }, '修改密码失败')
}

/** 校验管理员会话是否有效 */
export async function fetchAdminProfile () {
  return await getData('/admin/profile', '获取管理员信息失败')
}

/** 用户列表（可按用户名模糊筛选） */
export async function fetchUsers (keyword = '') {
  return await getData('/admin/users', '加载用户列表失败', keyword ? { keyword } : undefined)
}

/** 启用 / 停用用户账号 */
export async function setUserStatus (userId, enabled) {
  return await postData(`/admin/users/${userId}/status`, { enabled: enabled ? 1 : 0 }, '操作失败')
}

/** 全部沟通记录（可按关键词筛选） */
export async function fetchAllRecords (keyword = '') {
  return await getData('/admin/records', '加载记录失败', keyword ? { keyword } : undefined)
}

/** 删除一条沟通记录 */
export async function deleteAdminRecord (recordId) {
  let data
  try {
    ;({ data } = await http.delete(`/admin/records/${recordId}`))
  } catch (e) {
    throw toApiError(e, '删除失败')
  }
  return unwrap(data, '删除失败')
}

/** 数据统计 */
export async function fetchStats () {
  return await getData('/admin/stats', '加载统计失败')
}

/** 系统日志（倒序） */
export async function fetchLogs (limit = 200) {
  return await getData('/admin/logs', '加载日志失败', { limit })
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

async function getData (url, prefix, params) {
  let data
  try {
    ;({ data } = await http.get(url, { params }))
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