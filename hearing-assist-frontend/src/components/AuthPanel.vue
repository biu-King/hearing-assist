<template>
  <main class="auth">
    <section class="auth__card">
      <!-- 左：品牌与价值主张 -->
      <aside class="auth__hero">
        <BrandMark :kicker="BRAND.kicker" tone="dark" size="md" />

        <p class="auth__slogan">{{ BRAND.slogan }}</p>

        <ul class="auth__features">
          <li class="feat">
            <span class="feat__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M12 3.4a2.7 2.7 0 0 0-2.7 2.7v5.6a2.7 2.7 0 0 0 5.4 0V6.1A2.7 2.7 0 0 0 12 3.4z" />
                <path d="M5.8 11.2a6.2 6.2 0 0 0 12.4 0" />
                <path d="M12 17.4v3.2" />
              </svg>
            </span>
            <span class="feat__body">
              <strong>录音即刻转文字</strong>
              <em>清晰收音，方言也能识别</em>
            </span>
          </li>
          <li class="feat">
            <span class="feat__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M12 3.4c.9 3.7 1.9 4.7 5.6 5.6-3.7.9-4.7 1.9-5.6 5.6-.9-3.7-1.9-4.7-5.6-5.6 3.7-.9 4.7-1.9 5.6-5.6z" />
                <path d="M18.2 14.6c.45 1.9.95 2.4 2.85 2.85-1.9.45-2.4.95-2.85 2.85-.45-1.9-.95-2.4-2.85-2.85 1.9-.45 2.4-.95 2.85-2.85z" />
              </svg>
            </span>
            <span class="feat__body">
              <strong>自动提炼沟通要点</strong>
              <em>时间 · 地点 · 核心诉求 · 待办</em>
            </span>
          </li>
          <li class="feat">
            <span class="feat__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M4 9.6h3.2L11.4 6.4v11.2L7.2 14.4H4z" />
                <path d="M15.2 9.6a3.6 3.6 0 0 1 0 4.8" />
                <path d="M17.8 7a7.2 7.2 0 0 1 0 10" />
              </svg>
            </span>
            <span class="feat__body">
              <strong>把您想说的话说给对方听</strong>
              <em>打字或选常用语，一键朗读，沟通不再是单向的</em>
            </span>
          </li>
          <li class="feat">
            <span class="feat__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <rect x="2.8" y="4.4" width="18.4" height="11.6" rx="2" />
                <path d="M12 16v3.4" />
                <path d="M8.6 20.2h6.8" />
              </svg>
            </span>
            <span class="feat__body">
              <strong>大字模式 / 专注工作台</strong>
              <em>一键放大当前原话，嘈杂柜台也能看清，随时返回标准版</em>
            </span>
          </li>
        </ul>

        <p class="auth__privacy">声音仅用于本次识别，全程知情同意，不会出售或分享给第三方。</p>
      </aside>

      <!-- 右：登录 / 注册表单 -->
      <div class="auth__panel">
        <header class="auth__head">
          <h2 class="auth__title">{{ mode === 'login' ? '欢迎回来' : '创建账号' }}</h2>
          <p class="auth__subtitle">
            {{ mode === 'login' ? '登录后开始使用无障碍沟通辅助' : '注册一个新账号，即刻开始使用' }}
          </p>
        </header>

        <form class="auth__form" @submit.prevent="submit">
          <label class="field">
            <span class="field__label">用户名</span>
            <input
              v-model.trim="username"
              class="field__input"
              type="text"
              autocomplete="username"
              placeholder="2-50 个字符"
              :disabled="loading"
              required
            />
          </label>

          <label class="field">
            <span class="field__label">密码</span>
            <input
              v-model="password"
              class="field__input"
              type="password"
              :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
              placeholder="6-64 个字符"
              :disabled="loading"
              required
            />
          </label>

          <p v-if="errorMsg" class="auth__error" role="alert">{{ errorMsg }}</p>

          <button class="btn auth__submit" type="submit" :disabled="loading">
            {{ loading ? '请稍候…' : (mode === 'login' ? '登 录' : '注册并登录') }}
          </button>
        </form>

        <button class="btn btn--ghost auth__switch" type="button" :disabled="loading" @click="toggleMode">
          {{ mode === 'login' ? '还没有账号？去注册' : '已有账号？去登录' }}
        </button>

        <button class="auth__admin" type="button" :disabled="loading" @click="$emit('admin')">
          管理员登录入口
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M5 12h13" />
            <path d="M13.5 7.5 18 12l-4.5 4.5" />
          </svg>
        </button>
      </div>
    </section>
  </main>
</template>

<script setup>
import { ref } from 'vue'
import { login, register } from '../api/auth.js'
import BrandMark from './BrandMark.vue'
import { BRAND } from '../data/brand.js'
import { toUserMessage } from '../utils/safeMessage.js'

const emit = defineEmits(['authenticated', 'admin'])

/** login(登录) | register(注册) */
const mode = ref('login')
const username = ref('')
const password = ref('')
const loading = ref(false)
const errorMsg = ref('')

function toggleMode () {
  mode.value = mode.value === 'login' ? 'register' : 'login'
  errorMsg.value = ''
  password.value = ''
}

/** 前端先做一遍校验，减少无谓请求；后端仍会二次校验 */
function validate () {
  if (username.value.length < 2 || username.value.length > 50) {
    return '用户名需为 2-50 个字符'
  }
  if (password.value.length < 6 || password.value.length > 64) {
    return '密码需为 6-64 个字符'
  }
  return ''
}

async function submit () {
  const invalid = validate()
  if (invalid) {
    errorMsg.value = invalid
    return
  }

  loading.value = true
  errorMsg.value = ''
  try {
    if (mode.value === 'register') {
      // 注册接口不建立会话，成功后自动登录一次，使用户直接进入主界面
      await register(username.value, password.value)
    }
    const user = await login(username.value, password.value)
    emit('authenticated', user)
  } catch (e) {
    errorMsg.value = toUserMessage(e.message, '操作失败，请重试')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped lang="scss">
.auth {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  padding: 24px 0;
}

.auth__card {
  display: grid;
  grid-template-columns: 1.05fr 1fr;
  width: min(1080px, 100%);
  overflow: hidden;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-xl);
}

/* ---------- 左侧品牌区 ----------
   深墨底 + 一层极淡的墨晕（不是彩色光晕）。
   原来给四项能力各配一个淡彩色相，那是"彩色图标拼贴"的通用模板观感；
   现在统一为同一套墨金描边，靠图标形状区分功能。 */
.auth__hero {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 26px;
  padding: 46px 42px;
  color: var(--stage-text);
  background-color: var(--stage-bg);
  background-image:
    radial-gradient(620px 460px at 88% -12%, rgba(91, 141, 255, 0.10) 0%, transparent 62%);
}

/* 墨色纸纹：让深底不是死黑一片 */
.auth__hero::after {
  content: "";
  position: absolute;
  inset: 0;
  pointer-events: none;
  opacity: 0.55;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='200' height='200'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.8' numOctaves='3' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='200' height='200' filter='url(%23n)'/%3E%3C/svg%3E");
  background-size: 200px 200px;
  mix-blend-mode: overlay;
}

.auth__slogan {
  font-size: var(--fs-large);
  font-weight: 600;
  line-height: 1.5;
  color: #a9b5c8;
  text-wrap: balance;
}

.auth__features {
  display: flex;
  flex-direction: column;
  gap: 16px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.feat {
  display: flex;
  align-items: flex-start;
  gap: 14px;

  &__ico {
    flex: 0 0 auto;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 42px;
    height: 42px;
    color: var(--stage-primary);
    background-color: transparent;
    border: 1px solid var(--stage-border);
    border-radius: var(--radius-sm);

    svg {
      width: 21px;
      height: 21px;
      fill: none;
      stroke: currentColor;
      stroke-width: 1.6;
      stroke-linecap: round;
      stroke-linejoin: round;
    }
  }

  &__body {
    display: flex;
    flex-direction: column;
    gap: 2px;

    strong {
      font-size: var(--fs-body);
      font-weight: 600;
      color: var(--stage-text);
    }

    em {
      font-size: 16px;
      font-style: normal;
      color: var(--stage-text-sub);
    }
  }
}

.auth__privacy {
  margin-top: auto;
  padding-top: 18px;
  font-size: 16px;
  line-height: 1.6;
  color: var(--stage-text-sub);
  border-top: 1px solid var(--stage-border);
}

/* ---------- 右侧表单区 ---------- */
.auth__panel {
  display: flex;
  flex-direction: column;
  gap: 22px;
  padding: 46px 42px;
}

.auth__head {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.auth__title {
  font-family: var(--font-display);
  font-size: var(--fs-h1);
  font-weight: 600;
  letter-spacing: 0.01em;
  line-height: 1.3;
  color: var(--c-text);
}

.auth__subtitle {
  font-size: var(--fs-body);
  line-height: 1.7;
  color: var(--c-text-sub);
}

.auth__form {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.auth__error {
  padding: 14px 18px;
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border: 1px solid var(--c-danger);
  border-radius: var(--radius-sm);
}

.auth__submit {
  width: 100%;
  min-height: 72px;
  font-size: var(--fs-h3);
}

.auth__switch {
  width: 100%;
}

.auth__admin {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  width: 100%;
  padding: 10px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-primary-dark);
  background: transparent;
  border: 0;
  cursor: pointer;

  svg {
    width: 16px;
    height: 16px;
    fill: none;
    stroke: currentColor;
    stroke-width: 2;
    stroke-linecap: round;
    stroke-linejoin: round;
    transition: transform 0.18s ease;
  }

  &:hover {
    color: var(--c-primary);

    svg {
      transform: translateX(2px);
    }
  }
}

/* 窄屏：改为上下堆叠，品牌区在上 */
@media (max-width: 900px) {
  .auth__card {
    grid-template-columns: 1fr;
    width: min(620px, 100%);
  }

  .auth__hero {
    padding: 32px 28px;
    gap: 18px;
  }

  .auth__features {
    display: none;
  }

  .auth__privacy {
    margin-top: 0;
  }

  .auth__panel {
    padding: 32px 28px;
  }
}
</style>