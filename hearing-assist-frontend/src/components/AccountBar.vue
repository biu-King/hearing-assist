<template>
  <div ref="rootEl" class="account">
    <!-- 账户触发器：头像 + 名字 + 折叠箭头。
         原来是方角描边按钮，和顶栏的圆角语言不搭；
         改成胶囊后，鼠标扫过会整块轻轻浮起。 -->
    <button
      class="account__trigger"
      type="button"
      ref="triggerEl"
      aria-haspopup="menu"
      :aria-expanded="menuOpen"
      @click="toggleMenu"
    >
      <span class="account__avatar" aria-hidden="true">{{ initial }}</span>
      <span class="account__name">{{ user.username }}</span>
      <svg class="account__caret" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M6 9l6 6 6-6" />
      </svg>
    </button>

    <!-- 账户菜单：顶部一小块身份卡，下面才是动作。
         让用户先确认「我现在是哪个账号」，再执行退出这类不可逆操作。 -->
    <div v-if="menuOpen" ref="menuEl" class="account__menu" role="menu" aria-label="账户菜单">
      <div class="account__peek">
        <span class="account__avatar account__avatar--sm" aria-hidden="true">{{ initial }}</span>
        <span class="account__peek-text">
          <span class="account__peek-name">{{ user.username }}</span>
          <span class="account__peek-meta">
            {{ recordCount ? `已记录 ${recordCount} 次沟通` : '还没有沟通记录' }}
          </span>
        </span>
      </div>

      <div class="account__sep" role="separator"></div>

      <button class="account__item" role="menuitem" type="button" @click="openProfile">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="12" cy="8.5" r="3.6" />
          <path d="M4.8 20c0-3.6 3.2-5.6 7.2-5.6s7.2 2 7.2 5.6" />
        </svg>
        个人信息
      </button>
      <button class="account__item" role="menuitem" type="button" @click="openChange">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <rect x="4.5" y="10.5" width="15" height="9.5" rx="2.6" />
          <path d="M8 10.5V8a4 4 0 0 1 8 0v2.5" />
        </svg>
        修改密码
      </button>
      <button class="account__item" role="menuitem" type="button" @click="menuEmit('guide')">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="12" cy="12" r="8.2" />
          <path d="M9.6 9.4a2.5 2.5 0 1 1 3.4 2.3c-.7.3-1 .9-1 1.7" />
          <path d="M12 16.6h.01" />
        </svg>
        使用引导
      </button>
      <button class="account__item" role="menuitem" type="button" @click="menuEmit('consent')">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M12 3.4l6.6 2.6v5.2c0 4-2.7 7.3-6.6 8.6-3.9-1.3-6.6-4.6-6.6-8.6V6z" />
          <path d="M9.3 12.2l1.9 1.9 3.6-3.8" />
        </svg>
        隐私说明
      </button>

      <div class="account__sep" role="separator"></div>

      <button
        class="account__item account__item--danger"
        role="menuitem"
        type="button"
        @click="menuEmit('logout')"
      >
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M14.5 4.5H6.8A1.8 1.8 0 0 0 5 6.3v11.4a1.8 1.8 0 0 0 1.8 1.8h7.7" />
          <path d="M16.4 8.6L20 12l-3.6 3.4M20 12h-8.4" />
        </svg>
        退出登录
      </button>
    </div>

    <!-- ============ 个人信息 ============ -->
    <div
      v-if="profileOpen"
      class="modal"
      role="dialog"
      aria-modal="true"
      aria-labelledby="profile-title"
    >
      <div class="modal__box modal__box--profile">
        <!-- 身份区：浅蓝渐变底 + 大头像。
             这是用户自己的页面，第一眼应该看到「我是谁」，
             而不是一张从「用户名」开始的两列表格。 -->
        <header class="hero">
          <span class="hero__avatar" aria-hidden="true">{{ initial }}</span>
          <div class="hero__text">
            <h2 id="profile-title" class="hero__name">{{ user.username }}</h2>
            <p class="hero__meta">加入于 {{ formatTime(user.createdAt) }}</p>
          </div>
          <button class="hero__close" type="button" aria-label="关闭个人信息" @click="closeProfile">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M6 6l12 12M18 6L6 18" />
            </svg>
          </button>
        </header>

        <!-- 三个数字：只放「用起来会关心」的量，不做成报表 -->
        <div class="stats">
          <div class="stat">
            <span class="stat__value">{{ recordCount }}</span>
            <span class="stat__label">次沟通记录</span>
          </div>
          <div class="stat">
            <span class="stat__value">{{ daysTogether }}</span>
            <span class="stat__label">天相伴</span>
          </div>
          <div class="stat">
            <span class="stat__value stat__value--date">{{ lastUsedDate }}</span>
            <span class="stat__label">最近使用</span>
          </div>
        </div>

        <dl class="kv">
          <div class="kv__item">
            <dt>账号</dt>
            <dd>{{ user.username }}</dd>
          </div>
          <div class="kv__item">
            <dt>用户 ID</dt>
            <dd>{{ user.userId }}</dd>
          </div>
          <div class="kv__item kv__item--wide">
            <dt>注册时间</dt>
            <dd>{{ formatTime(user.createdAt) }}</dd>
          </div>
        </dl>

        <div class="modal__actions">
          <button class="btn btn--ghost btn--small" type="button" @click="openChangeFromProfile">
            修改密码
          </button>
          <button class="btn btn--small" type="button" @click="closeProfile">关闭</button>
        </div>
      </div>
    </div>

    <!-- ============ 修改密码 ============ -->
    <div
      v-if="changeOpen"
      class="modal"
      role="dialog"
      aria-modal="true"
      aria-labelledby="change-title"
    >
      <div class="modal__box">
        <h2 id="change-title" class="modal__title">
          {{ forceChange ? '请先修改初始密码' : '修改密码' }}
        </h2>

        <p v-if="forceChange" class="modal__hint">
          初始密码是公开信息，请改成只有您知道的密码，改好后即可开始录音。
        </p>

        <form class="modal__form" @submit.prevent="submitChange">
          <label class="field">
            <span class="field__label">原密码</span>
            <input
              v-model="oldPassword"
              class="field__input"
              type="password"
              autocomplete="current-password"
              :disabled="saving"
              required
            />
          </label>

          <label class="field">
            <span class="field__label">新密码（6-64 个字符）</span>
            <input
              v-model="newPassword"
              class="field__input"
              type="password"
              autocomplete="new-password"
              :disabled="saving"
              required
            />
          </label>

          <label class="field">
            <span class="field__label">确认新密码</span>
            <input
              v-model="confirmPassword"
              class="field__input"
              type="password"
              autocomplete="new-password"
              :disabled="saving"
              required
            />
          </label>

          <p
            v-if="msg"
            class="modal__msg"
            :class="ok ? 'modal__msg--ok' : 'modal__msg--err'"
            role="status"
          >
            {{ msg }}
          </p>

          <div class="modal__actions">
            <button class="btn" type="submit" :disabled="saving">
              {{ saving ? '提交中…' : '确认修改' }}
            </button>
            <button v-if="!forceChange" class="btn btn--ghost" type="button" :disabled="saving" @click="changeOpen = false">
              取消
            </button>
          </div>
        </form>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { changePassword } from '../api/auth.js'
import { toUserMessage } from '../utils/safeMessage.js'

const props = defineProps({
  /** 当前登录用户 {userId, username, createdAt} */
  user: { type: Object, required: true },
  /** 沟通记录总数（个人中心使用概览） */
  recordCount: { type: Number, default: 0 },
  /** 最近一次沟通时间 */
  lastUsedAt: { type: String, default: '' },
  /** true = 当前使用的是初始密码，必须改密后才能继续使用；弹窗不可取消 */
  forceChange: { type: Boolean, default: false }
})

const emit = defineEmits(['logout', 'guide', 'consent', 'changed'])

const profileOpen = ref(false)
const changeOpen = ref(false)

/** 账户下拉菜单是否展开 */
const menuOpen = ref(false)
const rootEl = ref(null)
const triggerEl = ref(null)
const menuEl = ref(null)

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const saving = ref(false)
const msg = ref('')
const ok = ref(false)

/** 头像占位：用户名首字（中文名即首字，英文名即首字母） */
const initial = computed(() => {
  const name = String(props.user?.username || '?').trim()
  return name ? Array.from(name)[0].toUpperCase() : '?'
})

/**
 * 「天相伴」：从注册那天算起。
 * 只算自然日（今天减注册日），不做「满 24 小时算一天」的精确换算——
 * 用户看到这个数字时想的是「用了多久」，不是考勤。
 */
const daysTogether = computed(() => {
  const raw = props.user?.createdAt
  if (!raw) return '—'
  const start = new Date(String(raw))
  if (Number.isNaN(start.getTime())) return '—'
  const diff = Date.now() - start.getTime()
  return Math.max(1, Math.floor(diff / 86400000) + 1)
})

/** 最近使用只显示日期：卡片里塞「2026-12-08 16:44」会挤成三行 */
const lastUsedDate = computed(() => {
  const raw = props.lastUsedAt
  if (!raw) return '—'
  const m = String(raw).match(/^(\d{4})-(\d{2})-(\d{2})/)
  return m ? `${m[2]}/${m[3]}` : '—'
})

function toggleMenu (event) {
  menuOpen.value = !menuOpen.value
  // 只有键盘打开（click 的 detail 为 0）才把焦点移到第一项。
  // 鼠标点开时若也自动聚焦，第一项会出现一圈蓝色焦点环，
  // 看起来像「已经被选中」，反而让人以为点错了。
  if (menuOpen.value && (!event || event.detail === 0)) focusFirstItem()
}

/** 菜单展开后把焦点移到第一项，便于键盘操作 */
async function focusFirstItem () {
  await nextTick()
  menuEl.value?.querySelector('.account__item')?.focus()
}

function closeMenu (restoreFocus = false) {
  if (!menuOpen.value) return
  menuOpen.value = false
  if (restoreFocus) triggerEl.value?.focus()
}

/** 菜单项动作：先收起菜单，再向外抛出事件或打开弹窗 */
function menuEmit (type) {
  closeMenu()
  emit(type)
}

function openProfile () {
  closeMenu()
  profileOpen.value = true
}

function closeProfile () {
  profileOpen.value = false
  // 关闭后把焦点还给入口，键盘用户不会「掉」在页面某处
  triggerEl.value?.focus()
}

function openChange () {
  closeMenu()
  resetChangeForm()
  changeOpen.value = true
}

/** 从个人信息直接跳到改密：先关个人页，避免两层弹窗叠着 */
function openChangeFromProfile () {
  profileOpen.value = false
  resetChangeForm()
  changeOpen.value = true
}

function resetChangeForm () {
  oldPassword.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  msg.value = ''
  ok.value = false
}

/** 点击菜单外部区域收起菜单 */
function onDocClick (e) {
  if (!menuOpen.value) return
  if (rootEl.value && !rootEl.value.contains(e.target)) closeMenu()
}

/**
 * Esc 逐层退出：菜单 → 个人信息 → 改密。
 * 改密在「强制修改」状态下不允许 Esc 关闭，
 * 否则用户会以为自己绕过了限制（实际录音仍然被禁用）。
 */
function onDocKeydown (e) {
  if (e.key !== 'Escape') return
  if (menuOpen.value) {
    closeMenu(true)
    return
  }
  if (profileOpen.value) {
    closeProfile()
    return
  }
  if (changeOpen.value && !props.forceChange) {
    changeOpen.value = false
    triggerEl.value?.focus()
  }
}

onMounted(() => {
  document.addEventListener('click', onDocClick)
  document.addEventListener('keydown', onDocKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocClick)
  document.removeEventListener('keydown', onDocKeydown)
})

async function submitChange () {
  msg.value = ''
  ok.value = false

  if (newPassword.value.length < 6 || newPassword.value.length > 64) {
    msg.value = '新密码需为 6-64 个字符'
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    msg.value = '两次输入的新密码不一致'
    return
  }

  saving.value = true
  try {
    await changePassword(oldPassword.value, newPassword.value)
    ok.value = true
    msg.value = '密码修改成功，请牢记新密码'
    // 通知父组件解除「必须改密」限制
    emit('changed')
    oldPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
  } catch (e) {
    msg.value = toUserMessage(e.message, '修改失败，请重试')
  } finally {
    saving.value = false
  }
}

// 初始密码必须改：进入强制状态就自动弹出改密弹窗
watch(() => props.forceChange, (forced) => {
  if (forced) {
    changeOpen.value = true
    ok.value = false
    msg.value = ''
  }
}, { immediate: true })

function formatTime (raw) {
  if (!raw) return '—'
  const m = String(raw).match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/)
  if (!m) return String(raw)
  return `${m[1]}-${m[2]}-${m[3]} ${m[4]}:${m[5]}`
}
</script>

<style scoped lang="scss">
.account {
  position: relative;
  display: inline-flex;
  align-items: center;
}

/* ---------- 触发器 ---------- */
.account__trigger {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  min-height: 42px;
  padding: 0 12px 0 6px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-pill);
  cursor: pointer;
  transition: border-color var(--dur) var(--ease), background-color var(--dur) var(--ease),
    transform var(--dur) var(--ease), box-shadow var(--dur) var(--ease);
}

.account__trigger:hover {
  background-color: var(--c-primary-soft);
  border-color: #c2d8ff;
  transform: translateY(-1px);
  box-shadow: var(--shadow-xs);
}

.account__trigger[aria-expanded="true"] {
  background-color: var(--c-primary-soft);
  border-color: var(--c-primary);
}

.account__avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  flex: none;
  font-family: var(--font-num);
  font-size: var(--fs-small);
  font-weight: 600;
  color: #ffffff;
  background-color: var(--c-primary-btn);
  border-radius: 50%;
  /* 头像自带一圈浅色外环，看起来像「贴」在按钮上而不是硬切出来 */
  box-shadow: 0 0 0 2px var(--c-surface), 0 0 0 3px rgba(22, 87, 224, 0.14);
}

.account__avatar--sm {
  width: 34px;
  height: 34px;
  font-size: var(--fs-tiny);
}

.account__caret {
  width: 14px;
  height: 14px;
  flex: none;
  fill: none;
  stroke: currentColor;
  stroke-width: 2.2;
  stroke-linecap: round;
  stroke-linejoin: round;
  opacity: 0.7;
  transition: transform var(--dur) var(--ease);
}

.account__trigger[aria-expanded="true"] .account__caret {
  transform: rotate(180deg);
}

/* ---------- 下拉菜单 ---------- */
.account__menu {
  position: absolute;
  top: calc(100% + 10px);
  right: 0;
  z-index: 60;
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 236px;
  padding: 8px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
  animation: menuIn 0.2s var(--ease-out) both;
}

/* 从右上角展开，而不是整块平移出现——展开方向与触发点一致才不别扭 */
@keyframes menuIn {
  from {
    opacity: 0;
    transform: translateY(-6px) scale(0.97);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

.account__peek {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 8px 10px 10px;
}

.account__peek-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.account__peek-name {
  font-size: var(--fs-small);
  font-weight: 700;
  color: var(--c-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.account__peek-meta {
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
}

.account__item {
  display: flex;
  align-items: center;
  gap: 11px;
  width: 100%;
  min-height: 44px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  text-align: left;
  color: var(--c-text);
  background: transparent;
  border: 0;
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease), color var(--dur-fast) var(--ease);

  svg {
    width: 17px;
    height: 17px;
    flex: none;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.7;
    stroke-linecap: round;
    stroke-linejoin: round;
    opacity: 0.72;
  }
}

.account__item:hover {
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);

  svg { opacity: 1; }
}

.account__item--danger {
  color: var(--c-danger);
}

.account__item--danger:hover {
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
}

.account__sep {
  height: 1px;
  margin: 5px 8px;
  background-color: var(--c-border);
}

/* ---------- 弹窗 ---------- */
.modal {
  position: fixed;
  inset: 0;
  z-index: 120;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background-color: rgba(16, 24, 40, 0.42);
  backdrop-filter: blur(7px);
  animation: veilIn 0.22s ease both;
}

@keyframes veilIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.modal__box {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 22px;
  width: min(560px, 100%);
  max-height: 90vh;
  padding: 30px;
  overflow-y: auto;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-xl);
  animation: boxIn 0.26s var(--ease-out) both;
}

@keyframes boxIn {
  from {
    opacity: 0;
    transform: translateY(14px) scale(0.985);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

/* 个人信息：内边距收一点，让 hero 区能贴边铺满 */
.modal__box--profile {
  gap: 18px;
  padding: 18px;
}

.modal__title {
  font-size: var(--fs-h2);
  font-weight: 700;
  letter-spacing: 0.4px;
  color: var(--c-text);
}

.modal__form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.modal__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  justify-content: flex-end;
}

.modal__hint {
  margin: 0;
  padding: 14px 16px;
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
  border-radius: var(--radius);
}

.modal__msg {
  padding: 13px 16px;
  font-size: var(--fs-small);
  font-weight: 600;
  border: 1px solid transparent;
  border-radius: var(--radius);

  &--ok {
    color: var(--c-signal-dark);
    background-color: var(--c-signal-soft);
    border-color: rgba(26, 127, 75, 0.22);
  }

  &--err {
    color: var(--c-danger-dark);
    background-color: var(--c-danger-soft);
    border-color: rgba(201, 42, 42, 0.2);
  }
}

/* ============ 个人信息页 ============ */
/* 身份区：极浅的蓝渐变，圆角与卡片一致。
   不做深色头图——这是每天都要打开的地方，重色块会累。 */
.hero {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 20px 22px;
  background: linear-gradient(135deg, #eef4ff 0%, #f7faff 62%, var(--c-surface) 100%);
  border-radius: var(--radius-lg);
}

.hero__avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 62px;
  height: 62px;
  flex: none;
  font-family: var(--font-num);
  font-size: var(--fs-h2);
  font-weight: 600;
  color: #ffffff;
  background: linear-gradient(150deg, #3d7bff, #1657e0);
  border-radius: 50%;
  box-shadow: 0 6px 16px rgba(22, 87, 224, 0.28);
}

.hero__text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.hero__name {
  font-size: var(--fs-h2);
  font-weight: 700;
  line-height: 1.3;
  color: var(--c-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hero__meta {
  font-size: var(--fs-small);
  color: var(--c-text-sub);
}

.hero__close {
  align-self: flex-start;
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  flex: none;
  color: var(--c-text-sub);
  background-color: rgba(255, 255, 255, 0.7);
  border: 0;
  border-radius: 50%;
  cursor: pointer;
  transition: background-color var(--dur-fast) ease, color var(--dur-fast) ease;

  svg {
    width: 16px;
    height: 16px;
    fill: none;
    stroke: currentColor;
    stroke-width: 2;
    stroke-linecap: round;
  }
}

.hero__close:hover {
  color: var(--c-text);
  background-color: #ffffff;
}

/* 三个数字：等宽分隔，不做成一排卡片——卡片套卡片会显得琐碎 */
.stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 14px 16px;
  background-color: var(--c-surface-sunken);
  border-radius: var(--radius);
}

.stat__value {
  font-family: var(--font-num);
  font-size: var(--fs-h3);
  font-weight: 700;
  line-height: 1.3;
  color: var(--c-primary-dark);
  font-variant-numeric: tabular-nums;
}

/* 日期比数字长，压两档并允许折行，避免把格子撑破 */
.stat__value--date {
  font-size: var(--fs-large);
}

.stat__label {
  font-size: var(--fs-tiny);
  font-weight: 500;
  color: var(--c-text-sub);
}

/* 键值区：两列小卡，标签在上、值在下 */
.kv {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin: 0;
}

.kv__item {
  padding: 12px 16px;
  background-color: var(--c-surface-sunken);
  border-radius: var(--radius);

  dt {
    font-size: var(--fs-tiny);
    font-weight: 600;
    letter-spacing: 0.04em;
    color: var(--c-text-sub);
  }

  dd {
    margin: 2px 0 0;
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--c-text);
    word-break: break-word;
  }
}

.kv__item--wide {
  grid-column: 1 / -1;
}

/* 窄屏：三个数字改成一列，日期独占一行不挤压 */
@media (max-width: 560px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stat:last-child {
    grid-column: 1 / -1;
  }

  .kv {
    grid-template-columns: 1fr;
  }
}
</style>
