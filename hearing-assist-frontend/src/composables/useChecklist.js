import { ref, watch } from 'vue'

/**
 * 核对清单的共享状态。
 *
 * 为什么做成模块级单例：场景剧本的「必问清单」与「核对清单」板块
 * 操作的是同一批条目——用户在剧本里勾掉的，到核对清单里就该是已确认状态。
 * 若各组件各存一份，两处状态会打架，用户会以为自己没勾过。
 *
 * 为什么存 localStorage：清单是跨会话累积的个人资产，
 * 「上次在银行没问完的问题」不应该因为关掉页面就消失。
 */

const STORAGE_KEY = 'ha.checklist.v1'

/** 读取已勾选条目；解析失败或隐私模式不可写时返回空数组，不阻断界面 */
function loadDone () {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.filter((x) => typeof x === 'string') : []
  } catch (e) {
    return []
  }
}

const done = ref(loadDone())

watch(done, (value) => {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(value))
  } catch (e) {
    // 隐私模式下 localStorage 写入会抛错；勾选状态此时仅存在于内存，不影响使用
  }
}, { deep: true })

/**
 * @returns {{done: import('vue').Ref<string[]>, isDone: (key:string)=>boolean, toggle: (key:string)=>void, clear: ()=>void}}
 */
export function useChecklist () {
  /** 该条目是否已确认 */
  function isDone (key) {
    return done.value.indexOf(key) !== -1
  }

  /** 切换条目状态 */
  function toggle (key) {
    const index = done.value.indexOf(key)
    if (index === -1) done.value.push(key)
    else done.value.splice(index, 1)
  }

  /** 清空全部确认状态 */
  function clear () {
    done.value = []
  }

  return { done, isDone, toggle, clear }
}
