<template>
  <div class="admin">
    <!-- 会话校验中 -->
    <p v-if="checking" class="admin-loading" role="status">正在加载…</p>

    <!-- 未登录：管理员登录表单 -->
    <main v-else-if="!admin" class="admin-login">
      <section class="admin-login__card">
        <header class="admin-login__head">
          <h1 class="admin-login__title">管理员后台</h1>
          <p class="admin-login__subtitle">仅限系统维护者登录</p>
        </header>

        <form class="admin-login__form" @submit.prevent="doLogin">
          <label class="field">
            <span class="field__label">管理员账号</span>
            <input v-model.trim="username" class="field__input" type="text" autocomplete="username" :disabled="logging" required />
          </label>
          <label class="field">
            <span class="field__label">密码</span>
            <input v-model="password" class="field__input" type="password" autocomplete="current-password" :disabled="logging" required />
          </label>

          <p v-if="loginError" class="admin-login__error" role="alert">{{ loginError }}</p>

          <button class="btn admin-login__submit" type="submit" :disabled="logging">
            {{ logging ? '登录中…' : '登 录' }}
          </button>
        </form>

        <button class="btn btn--ghost admin-login__back" type="button" @click="$emit('exit')">
          <svg class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M19 12H6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
            <path d="M10.5 7.5 6 12l4.5 4.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          返回用户端
        </button>
      </section>
    </main>

    <!-- 已登录但仍使用初始密码：先改密才能使用后台 -->
    <template v-else-if="admin.mustChangePassword">
      <main class="admin-login">
        <section class="admin-login__card">
          <header class="admin-login__head">
            <h1 class="admin-login__title">请先修改初始密码</h1>
            <p class="admin-login__subtitle">初始密码是公开信息，改成您自己的密码后才能进入后台</p>
          </header>

          <form class="admin-login__form" @submit.prevent="submitAdminPassword">
            <label class="field">
              <span class="field__label">原密码</span>
              <input v-model="oldPassword" class="field__input" type="password" autocomplete="current-password" :disabled="saving" required />
            </label>
            <label class="field">
              <span class="field__label">新密码（6-64 个字符）</span>
              <input v-model="newPassword" class="field__input" type="password" autocomplete="new-password" :disabled="saving" required />
            </label>
            <label class="field">
              <span class="field__label">确认新密码</span>
              <input v-model="confirmPassword" class="field__input" type="password" autocomplete="new-password" :disabled="saving" required />
            </label>

            <p v-if="passwordMsg" class="admin-login__error" role="alert">{{ passwordMsg }}</p>

            <button class="btn admin-login__submit" type="submit" :disabled="saving">
              {{ saving ? '提交中…' : '确认修改' }}
            </button>
          </form>

          <button class="btn btn--ghost admin-login__back" type="button" @click="doLogout">
            退出登录
          </button>
        </section>
      </main>
    </template>

    <!-- 已登录：后台主界面 -->
    <template v-else>
      <header class="admin-header">
        <div class="admin-header__text">
          <h1 class="admin-header__title">管理员后台</h1>
          <p class="admin-header__sub">当前管理员：{{ admin.username }}</p>
        </div>
        <div class="admin-header__actions">
          <button class="btn btn--ghost btn--small" type="button" @click="$emit('exit')">用户端</button>
          <button class="btn btn--danger btn--small" type="button" @click="doLogout">退出登录</button>
        </div>
      </header>

      <nav class="admin-tabs" aria-label="后台功能切换">
        <button
          v-for="t in tabs"
          :key="t.key"
          class="admin-tab"
          :class="{ 'admin-tab--active': tab === t.key }"
          type="button"
          :aria-current="tab === t.key ? 'page' : undefined"
          @click="switchTab(t.key)"
        >
          {{ t.label }}
        </button>
      </nav>

      <p v-if="error" class="admin-error" role="alert">
        {{ error }}
        <button class="admin-error__close" type="button" aria-label="关闭提示" @click="error = ''">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M6 6l12 12M18 6L6 18" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" />
          </svg>
        </button>
      </p>

      <!-- 概览：数据统计 -->
      <section v-if="tab === 'stats'" class="admin-panel">
        <h2 class="admin-panel__title">数据统计</h2>
        <div class="stat-grid">
          <div v-for="c in statCards" :key="c.key" class="stat-card" :class="`stat-card--${c.key}`">
            <span class="stat-card__num">{{ c.value }}</span>
            <span class="stat-card__label">{{ c.label }}</span>
          </div>
        </div>

        <!-- 图表：纯 CSS 绘制，不引入任何图表库；等统计数据到位再挂载，
             避免先以全 0 渲染再过渡，出现「所有条形一样长」的瞬间 -->
        <div v-if="statsLoaded" class="charts">
          <article class="chart">
            <h3 class="chart__title">用户账号状态</h3>
            <div class="donut-wrap">
              <div
                class="donut"
                :class="{ 'donut--empty': !hasUsers }"
                :style="donutStyle"
                role="img"
                :aria-label="`已启用 ${enabledUsers} 人，已停用 ${disabledUsers} 人`"
              >
                <span class="donut__hole">
                  <strong class="donut__num">{{ hasUsers ? `${enabledPercent}%` : '—' }}</strong>
                  <span class="donut__cap">账号启用率</span>
                </span>
              </div>
              <ul class="legend">
                <li class="legend__item">
                  <span class="legend__dot legend__dot--on" aria-hidden="true"></span>
                  已启用 {{ enabledUsers }} 人
                </li>
                <li class="legend__item">
                  <span class="legend__dot legend__dot--off" aria-hidden="true"></span>
                  已停用 {{ disabledUsers }} 人
                </li>
              </ul>
            </div>
          </article>

          <article class="chart">
            <h3 class="chart__title">数据规模对比</h3>
            <ul class="bars">
              <li v-for="b in barItems" :key="b.key" class="bar">
                <span class="bar__label">{{ b.label }}</span>
                <span class="bar__track">
                  <span
                    class="bar__fill"
                    :class="{ 'bar__fill--zero': !b.value }"
                    :style="{ width: `${b.percent}%` }"
                  ></span>
                </span>
                <span class="bar__value">{{ b.value }}</span>
              </li>
            </ul>
          </article>
        </div>
      </section>

      <!-- 用户管理 -->
      <section v-else-if="tab === 'users'" class="admin-panel">
        <h2 class="admin-panel__title">用户管理</h2>
        <form class="admin-search" @submit.prevent="loadUsers">
          <label class="sr-only" for="admin-user-search">按用户名搜索</label>
          <input id="admin-user-search" v-model.trim="userKeyword" class="field__input" type="search" placeholder="按用户名搜索" />
          <button class="btn btn--small" type="submit">搜索</button>
        </form>

        <div class="admin-table-wrap">
          <table class="admin-table">
            <thead>
              <tr><th>ID</th><th>用户名</th><th>注册时间</th><th>状态</th><th>操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="u in users" :key="u.userId">
                <td>{{ u.userId }}</td>
                <td>{{ u.username }}</td>
                <td>{{ formatTime(u.createdAt) }}</td>
                <td>
                  <span class="tag" :class="u.enabled ? 'tag--ok' : 'tag--off'">
                    {{ u.enabled ? '已启用' : '已停用' }}
                  </span>
                </td>
                <td>
                  <button
                    class="btn btn--small"
                    :class="u.enabled ? 'btn--danger' : ''"
                    type="button"
                    @click="toggleUser(u)"
                  >
                    {{ u.enabled ? '停用' : '启用' }}
                  </button>
                </td>
              </tr>
              <tr v-if="!users.length"><td colspan="5" class="admin-table__empty">暂无用户</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- 记录管理 -->
      <section v-else-if="tab === 'records'" class="admin-panel">
        <h2 class="admin-panel__title">记录管理</h2>
        <form class="admin-search" @submit.prevent="loadRecords">
          <label class="sr-only" for="admin-record-search">按关键词搜索记录</label>
          <input id="admin-record-search" v-model.trim="recordKeyword" class="field__input" type="search" placeholder="按关键词搜索转写文本或摘要" />
          <button class="btn btn--small" type="submit">搜索</button>
        </form>

        <div class="admin-table-wrap">
          <table class="admin-table">
            <thead>
              <tr><th>ID</th><th>所属用户</th><th>时间</th><th>转写文本</th><th>操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="r in records" :key="r.id">
                <td>{{ r.id }}</td>
                <td>{{ r.username }}</td>
                <td>{{ formatTime(r.createdAt) }}</td>
                <td class="admin-table__text">{{ r.transcript || '（无内容）' }}</td>
                <td>
                  <button class="btn btn--danger btn--small" type="button" @click="removeRecord(r)">删除</button>
                </td>
              </tr>
              <tr v-if="!records.length"><td colspan="5" class="admin-table__empty">暂无记录</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- 系统日志 -->
      <section v-else class="admin-panel">
        <h2 class="admin-panel__title">系统日志</h2>
        <div class="log-list">
          <div v-for="l in logs" :key="l.id" class="log-item">
            <span class="log-item__time">{{ formatTime(l.createdAt) }}</span>
            <span class="log-item__action">{{ l.action }}</span>
            <span class="log-item__actor">{{ l.actorType }}:{{ l.actorName || l.actorId || '-' }}</span>
            <span class="log-item__detail">{{ l.detail }}</span>
          </div>
          <p v-if="!logs.length" class="log-item">暂无日志</p>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import {
  adminLogin,
  adminLogout,
  adminChangePassword,
  fetchAdminProfile,
  fetchUsers,
  setUserStatus,
  fetchAllRecords,
  deleteAdminRecord,
  fetchStats,
  fetchLogs
} from '../api/admin.js'
import { toUserMessage } from '../utils/safeMessage.js'
import { confirmDialog } from '../composables/useConfirm.js'
import { toastError, toastSuccess } from '../composables/useToast.js'

/** 当前管理员 {adminId, username, createdAt}；null 表示未登录 */
const admin = ref(null)
/** 首屏会话校验中 */
const checking = ref(true)

const username = ref('')
const password = ref('')
const logging = ref(false)

/** 强制改密：初始口令公开，必须先换掉才能进后台 */
const saving = ref(false)
const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const passwordMsg = ref('')
const loginError = ref('')

/** 当前标签页：stats / users / records / logs */
const tab = ref('stats')
const tabs = [
  { key: 'stats', label: '数据统计' },
  { key: 'users', label: '用户管理' },
  { key: 'records', label: '记录管理' },
  { key: 'logs', label: '系统日志' }
]

const error = ref('')
const stats = ref({})
const users = ref([])
const records = ref([])
const logs = ref([])
const userKeyword = ref('')
const recordKeyword = ref('')

/** 统计卡片（把后端返回的对象转成可循环的数组） */
const statCards = computed(() => [
  { key: 'totalUsers', label: '总用户数', value: stats.value.totalUsers ?? 0 },
  { key: 'totalRecords', label: '总沟通次数', value: stats.value.totalRecords ?? 0 },
  { key: 'disabledUsers', label: '停用用户数', value: stats.value.disabledUsers ?? 0 },
  { key: 'totalAdmins', label: '管理员数', value: stats.value.totalAdmins ?? 0 },
  { key: 'totalLogs', label: '日志条数', value: stats.value.totalLogs ?? 0 }
])

const totalUsers = computed(() => Number(stats.value.totalUsers) || 0)
const disabledUsers = computed(() => Number(stats.value.disabledUsers) || 0)
const enabledUsers = computed(() => Math.max(0, totalUsers.value - disabledUsers.value))
const hasUsers = computed(() => totalUsers.value > 0)

/** 统计数据是否已经返回（未返回时先不渲染图表） */
const statsLoaded = computed(() => stats.value.totalUsers != null)

/** 账号启用率（四舍五入到整数百分比） */
const enabledPercent = computed(() =>
  hasUsers.value ? Math.round((enabledUsers.value / totalUsers.value) * 100) : 0
)

/** 环形图：用 conic-gradient 的角度实现，--on 为百分比数值 */
const donutStyle = computed(() => ({ '--on': enabledPercent.value }))

/** 横向条形图：各项相对最大值归一化，便于直观比较量级 */
const barItems = computed(() => {
  const max = Math.max(1, ...statCards.value.map((c) => Number(c.value) || 0))
  return statCards.value.map((c) => ({
    key: c.key,
    label: c.label,
    value: c.value,
    percent: Math.round(((Number(c.value) || 0) / max) * 100)
  }))
})

onMounted(bootstrap)

/** 首屏：先校验管理员会话，有效则直接进入后台 */
async function bootstrap () {
  try {
    admin.value = await fetchAdminProfile()
    await refreshAll()
  } catch (e) {
    admin.value = null
  } finally {
    checking.value = false
  }
}

async function doLogin () {
  loginError.value = ''
  if (!username.value || !password.value) {
    loginError.value = '请输入管理员账号和密码'
    return
  }
  logging.value = true
  try {
    admin.value = await adminLogin(username.value, password.value)
    password.value = ''
    await refreshAll()
  } catch (e) {
    loginError.value = e.message || '登录失败，请重试'
  } finally {
    logging.value = false
  }
}

/** 管理员修改初始密码 */
async function submitAdminPassword () {
  passwordMsg.value = ''
  if (!oldPassword.value) {
    passwordMsg.value = '请输入原密码'
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    passwordMsg.value = '两次输入的新密码不一致'
    return
  }
  saving.value = true
  try {
    await adminChangePassword(oldPassword.value, newPassword.value)
    admin.value = { ...admin.value, mustChangePassword: false }
    oldPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    await refreshAll()
  } catch (e) {
    passwordMsg.value = e.message || '修改失败，请重试'
  } finally {
    saving.value = false
  }
}

async function doLogout () {
  await adminLogout()
  admin.value = null
  stats.value = {}
  users.value = []
  records.value = []
  logs.value = []
  tab.value = 'stats'
}

/** 登录后一次性拉取全部数据 */
async function refreshAll () {
  error.value = ''
  await loadStats()
  await loadUsers()
  await loadRecords()
  await loadLogs()
}

function switchTab (key) {
  tab.value = key
  if (key === 'stats') loadStats()
  else if (key === 'users') loadUsers()
  else if (key === 'records') loadRecords()
  else loadLogs()
}

async function loadStats () {
  try { stats.value = await fetchStats() } catch (e) { error.value = e.message }
}

async function loadUsers () {
  try { users.value = await fetchUsers(userKeyword.value) } catch (e) { error.value = e.message }
}

async function loadRecords () {
  try { records.value = await fetchAllRecords(recordKeyword.value) } catch (e) { error.value = e.message }
}

async function loadLogs () {
  try { logs.value = await fetchLogs() } catch (e) { error.value = e.message }
}

/** 启用 / 停用用户 */
async function toggleUser (u) {
  const next = !u.enabled
  const ok = await confirmDialog({
    title: next ? '启用用户' : '停用用户',
    message: `确定${next ? '启用' : '停用'}用户「${u.username}」吗？`,
    detail: next ? '启用后该用户可以重新登录并使用系统。' : '停用后该用户将无法登录，已有数据不受影响。',
    confirmText: next ? '启用' : '停用',
    tone: next ? 'default' : 'danger'
  })
  if (!ok) return
  try {
    await setUserStatus(u.userId, next)
    await loadUsers()
    await loadStats()
  } catch (e) {
    error.value = e.message
  }
}

/** 删除记录 */
async function removeRecord (r) {
  const ok = await confirmDialog({
    title: '删除沟通记录',
    message: `确定删除记录 #${r.id} 吗？`,
    detail: '删除后不可恢复。',
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return
  try {
    await deleteAdminRecord(r.id)
    await loadRecords()
    await loadStats()
    await loadLogs()
  } catch (e) {
    error.value = e.message
  }
}

/** 2026-10-08T09:39:35 → 2026-10-08 09:39 */
function formatTime (raw) {
  if (!raw) return '—'
  const m = String(raw).match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/)
  if (!m) return String(raw)
  return `${m[1]}-${m[2]}-${m[3]} ${m[4]}:${m[5]}`
}
</script>

<style scoped lang="scss">
.admin {
  display: flex;
  flex-direction: column;
  gap: 20px;
  width: 100%;
}

.admin-loading {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 80px 24px;
  font-size: var(--fs-large);
  color: var(--c-text-sub);
}

/* ---------- 登录 ---------- */
.admin-login {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  padding: 24px 0;
}

.admin-login__card {
  display: flex;
  flex-direction: column;
  gap: 22px;
  width: min(560px, 100%);
  padding: 44px 40px;
  background-color: #fff;
  border: 1px solid var(--c-border-strong);
  border-top: 3px solid var(--c-primary-dark);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}

.admin-login__head {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.admin-login__title {
  font-size: var(--fs-h1);
  font-weight: 600;
  letter-spacing: 2px;
  color: var(--c-text);
}

.admin-login__subtitle {
  font-size: var(--fs-large);
  color: var(--c-text-sub);
}

.admin-login__form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.admin-login__error {
  padding: 14px 18px;
  font-size: var(--fs-body);
  font-weight: 700;
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border: 1px solid var(--c-danger);
  border-left: 3px solid var(--c-danger);
  border-radius: var(--radius-sm);
}

.admin-login__submit {
  width: 100%;
  /* 登录是低频操作，按钮不必占据整块视觉重量，
     之前 84px 的巨型按钮让它看起来像营销落地页 */
  min-height: 52px;
  font-size: var(--fs-body);
}

/* ---------- 顶栏 ---------- */
.admin-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  padding-bottom: 16px;
  border-bottom: 5px solid var(--c-primary-dark);

  &__title {
    font-size: var(--fs-h1);
    font-weight: 600;
    color: var(--c-text);
  }

  &__sub {
    margin-top: 6px;
    font-size: var(--fs-body);
    color: var(--c-text-sub);
  }

  &__actions {
    display: flex;
    gap: 12px;
    flex-wrap: wrap;
  }
}

.admin-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}

.admin-tab {
  min-height: 60px;
  padding: 0 24px;
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 3px solid var(--c-border);
  border-radius: var(--radius-sm);
  cursor: pointer;

  &:hover {
    border-color: var(--c-primary);
  }

  &--active {
    color: #fff;
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-dark);
  }
}

.admin-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 16px 22px;
  font-size: var(--fs-body);
  font-weight: 700;
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border: 1px solid var(--c-danger);
  border-left: 3px solid var(--c-danger);
  border-radius: var(--radius-sm);

  &__close {
    min-width: 44px;
    min-height: 44px;
    font-size: var(--fs-h3);
    color: var(--c-danger-dark);
    background: transparent;
    border: 2px solid var(--c-danger);
    border-radius: 2px;
    cursor: pointer;
  }
}

/* ---------- 面板 ---------- */
.admin-panel {
  padding: 24px;
  background-color: var(--c-surface);
  border: 3px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow);

  &__title {
    padding-bottom: 14px;
    margin-bottom: 18px;
    font-size: var(--fs-h2);
    font-weight: 600;
    color: var(--c-text);
    border-bottom: 3px solid var(--c-border);
  }
}

.admin-search {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 18px;

  .field__input {
    flex: 1 1 220px;
  }
}

/* ---------- 统计卡片 ---------- */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 18px;
}

.stat-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 24px 22px;
  text-align: center;
  background-color: #fff;
  border: 3px solid var(--c-primary);
  border-radius: var(--radius);

  &__num {
    font-size: 52px;
    font-weight: 600;
    color: var(--c-primary-dark);
  }

  &__label {
    font-size: var(--fs-body);
    font-weight: 700;
    color: var(--c-text-sub);
  }
}

/* ---------- 表格 ---------- */
.admin-table-wrap {
  overflow-x: auto;
}

.admin-table {
  width: 100%;
  min-width: 720px;
  border-collapse: collapse;
  font-size: var(--fs-body);

  th,
  td {
    padding: 14px 16px;
    text-align: left;
    border-bottom: 2px solid var(--c-border);
    vertical-align: top;
  }

  th {
    font-weight: 600;
    color: var(--c-text-sub);
    background-color: var(--c-surface-sunken);
  }

  td {
    color: var(--c-text);
  }

  &__text {
    max-width: 420px;
    line-height: 1.5;
    word-break: break-word;
  }

  &__empty {
    text-align: center;
    color: var(--c-text-sub);
  }
}

.tag {
  display: inline-block;
  padding: 3px 10px;
  font-size: var(--fs-small);
  font-weight: 600;
  border: 1px solid transparent;
  /* 方角标签：与用户端一致。药丸形是「千篇一律」的典型标志，
     用户端已在上一轮全部改掉，后台不能留两套语言。 */
  border-radius: 2px;

  &--ok {
    color: var(--c-success);
    background-color: var(--c-signal-soft);
    border-color: var(--c-success);
  }

  &--off {
    color: var(--c-danger-dark);
    background-color: var(--c-danger-soft);
    border-color: var(--c-danger);
  }
}

/* ---------- 日志 ---------- */
.log-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 66vh;
  overflow-y: auto;
}

.log-item {
  display: grid;
  grid-template-columns: 170px 190px 180px 1fr;
  gap: 12px;
  padding: 12px 16px;
  font-size: var(--fs-small);
  background-color: #fff;
  border: 2px solid var(--c-border);
  border-radius: var(--radius-sm);

  &__time {
    font-weight: 700;
    color: var(--c-text-sub);
  }

  &__action {
    font-weight: 600;
    color: var(--c-primary-dark);
  }

  &__actor {
    color: var(--c-text-sub);
  }

  &__detail {
    color: var(--c-text);
    word-break: break-word;
  }
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

@media (max-width: 900px) {
  .log-item {
    grid-template-columns: 1fr;
  }
}

/* ============================================================
   设计系统对齐（v3 静奢：发丝描边 + 平面青铜 + 克制阴影）
   ============================================================ */
.btn-ico {
  width: 18px;
  height: 18px;
  flex: 0 0 auto;
}

.admin-login__back {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
}

.admin-loading {
  color: var(--c-text-sub);
}

.admin-login__card {
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: none;
}

.admin-login__title {
  font-weight: 700;
  letter-spacing: 1px;
}

.admin-login__submit {
  min-height: 64px;
}

.admin-login__error {
  font-weight: 600;
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border: 1px solid var(--c-danger);
  border-radius: var(--radius-sm);
}

.admin-header {
  padding-bottom: 18px;
  border-bottom: 1px solid var(--c-border);
}

.admin-tab {
  font-weight: 600;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-pill);
  box-shadow: none;
  transition: color 0.18s ease, background-color 0.18s ease, border-color 0.18s ease;

  &:hover {
    border-color: var(--c-primary);
  }

  &--active {
    color: #ffffff;
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-dark);
  }
}

.admin-error {
  font-weight: 600;
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border: 1px solid var(--c-danger);
  border-radius: var(--radius-sm);

  &__close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 44px;
    min-height: 44px;
    color: var(--c-danger-dark);
    background: transparent;
    border: 1px solid var(--c-danger);
    border-radius: var(--radius-sm);
    cursor: pointer;

    svg {
      width: 18px;
      height: 18px;
      fill: none;
      stroke: currentColor;
      stroke-width: 2.2;
      stroke-linecap: round;
    }
  }
}

.admin-panel {
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: none;

  &__title {
    font-weight: 700;
    border-bottom: 1px solid var(--c-border);
  }
}

.stat-card {
  position: relative;
  overflow: hidden;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  box-shadow: none;
  transition: border-color 0.2s ease;

  &::before {
    content: '';
    position: absolute;
    inset: 0 0 auto 0;
    height: 3px;
    background-color: var(--c-primary);
  }

  &:hover {
    border-color: var(--c-primary);
  }

  /* 每个指标一个语义色，与主界面的功能色映射同源：
     用户=蓝、沟通=绿、停用=红、管理员=紫、日志=橙。
     五张卡片不再长得一模一样，一眼能看出各自是什么。 */
  &--totalUsers::before { background-color: var(--c-primary); }
  &--totalRecords::before { background-color: var(--c-accent); }
  &--disabledUsers::before { background-color: var(--c-danger-mark); }
  &--totalAdmins::before { background-color: var(--c-tertiary); }
  &--totalLogs::before { background-color: var(--c-quartary); }

  &--totalUsers:hover { border-color: var(--c-primary); }
  &--totalRecords:hover { border-color: var(--c-accent); }
  &--disabledUsers:hover { border-color: var(--c-danger-mark); }
  &--totalAdmins:hover { border-color: var(--c-tertiary); }
  &--totalLogs:hover { border-color: var(--c-quartary); }

  &__num {
    font-family: var(--font-num);
    font-size: 52px;
    font-weight: 700;
    letter-spacing: 1px;
    color: var(--c-primary-dark);
  }

  &__label {
    font-weight: 600;
  }
}

.admin-table {
  th {
    font-weight: 600;
    color: var(--c-text-sub);
    background-color: var(--c-surface-sunken);
    border-bottom: 1px solid var(--c-border);
  }

  td {
    border-bottom: 1px solid var(--c-border);
  }
}

.tag {
  font-weight: 600;
  border-width: 1px;
}

.tag--ok {
  color: var(--c-signal);
  background-color: var(--c-signal-soft);
  border-color: var(--c-signal-mark);
}

.tag--off {
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border-color: var(--c-danger);
}

.log-item {
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-sm);

  &__action {
    font-weight: 600;
  }
}

/* ============================================================
   统计图表（纯 CSS 绘制，不引入任何图表库）
   ============================================================ */
.charts {
  display: grid;
  grid-template-columns: minmax(300px, 1fr) minmax(320px, 1.5fr);
  gap: 20px;
  margin-top: 24px;
}

.chart {
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding: 22px 24px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  box-shadow: none;

  &__title {
    padding-bottom: 12px;
    font-size: var(--fs-h3);
    font-weight: 600;
    color: var(--c-text);
    border-bottom: 1px solid var(--c-border);
  }
}

/* 环形图：conic-gradient 表达启用 / 停用占比 */
.donut-wrap {
  display: flex;
  align-items: center;
  gap: 28px;
  flex-wrap: wrap;
}

.donut {
  --on: 0;

  position: relative;
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 168px;
  height: 168px;
  background-image: conic-gradient(var(--c-signal-mark) calc(var(--on) * 1%), var(--c-surface-sunken) 0);
  border-radius: 50%;

  /* 无用户时不显示色环，避免误读为「100% 停用」 */
  &--empty {
    background-image: none;
    background-color: var(--c-surface-sunken);
  }

  &__hole {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    width: 116px;
    height: 116px;
    background-color: var(--c-surface);
    border-radius: 50%;
    box-shadow: inset 0 1px 4px rgba(27, 25, 23, 0.08);
  }

  &__num {
    font-family: var(--font-num);
    font-size: 34px;
    font-weight: 700;
    line-height: 1;
    color: var(--c-primary-dark);
  }

  &__cap {
    font-size: 14px;
    font-weight: 600;
    color: var(--c-text-sub);
  }
}

.legend {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;

  &__item {
    display: flex;
    align-items: center;
    gap: 10px;
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--c-text);
  }

  &__dot {
    width: 16px;
    height: 16px;
    border-radius: 5px;

    &--on {
      background-color: var(--c-signal-mark);
    }

    &--off {
      background-color: var(--c-danger);
    }
  }
}

/* 横向条形图：各项相对最大值归一化 */
.bars {
  display: flex;
  flex-direction: column;
  gap: 16px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.bar {
  display: grid;
  grid-template-columns: 118px 1fr 64px;
  align-items: center;
  gap: 14px;

  &__label {
    font-size: var(--fs-small);
    font-weight: 700;
    color: var(--c-text-sub);
  }

  &__track {
    display: block;
    height: 22px;
    overflow: hidden;
    background-color: var(--c-surface-sunken);
    border: 1px solid var(--c-border);
    border-radius: var(--radius-pill);
  }

  &__fill {
    display: block;
    height: 100%;
    min-width: 6px;
    background-color: var(--c-primary);
    border-radius: var(--radius-pill);
    transition: width 0.5s var(--ease-out);

    /* 数值为 0 时不保留最小宽度，避免看起来「有一点量」 */
    &--zero {
      min-width: 0;
    }
  }

  &__value {
    font-family: var(--font-num);
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--c-primary-dark);
    text-align: right;
  }
}

@media (max-width: 1000px) {
  .charts {
    grid-template-columns: 1fr;
  }

  .bar {
    grid-template-columns: 96px 1fr 56px;
  }
}
</style>