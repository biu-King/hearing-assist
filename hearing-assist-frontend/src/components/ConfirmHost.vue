<template>
  <Teleport to="body">
    <div v-if="confirmState" class="cfm">
      <div class="cfm__mask" @click="cancel" />

      <div
        ref="boxEl"
        class="cfm__box"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="cfm-title"
        aria-describedby="cfm-msg"
        @keydown="onKeydown"
      >
        <div class="cfm__head">
          <!-- 危险语气用红色图标，普通用蓝色：形状一致，颜色区分轻重 -->
          <span class="cfm__icon" :class="`cfm__icon--${confirmState.tone}`" aria-hidden="true">
            <svg v-if="confirmState.tone === 'danger'" viewBox="0 0 24 24">
              <path d="M12 8.5v5.2" />
              <path d="M12 17v.3" />
              <path d="M10.3 3.9 2.6 17.4a2 2 0 0 0 1.7 3h15.4a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0Z" />
            </svg>
            <svg v-else viewBox="0 0 24 24">
              <circle cx="12" cy="12" r="9" />
              <path d="M12 8v4.5" />
              <path d="M12 16v.3" />
            </svg>
          </span>
          <h2 id="cfm-title" class="cfm__title">{{ confirmState.title }}</h2>
        </div>

        <p id="cfm-msg" class="cfm__message">{{ confirmState.message }}</p>
        <p v-if="confirmState.detail" class="cfm__detail">{{ confirmState.detail }}</p>

        <div class="cfm__acts">
          <!-- 默认焦点落在取消上：误触 Enter 不会执行破坏性操作 -->
          <button ref="cancelBtn" class="btn btn--ghost btn--small" type="button" @click="cancel">
            {{ confirmState.cancelText }}
          </button>
          <button
            class="btn btn--small"
            :class="{ 'btn--danger': confirmState.tone === 'danger' }"
            type="button"
            @click="accept"
          >
            {{ confirmState.confirmText }}
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
import { nextTick, ref, watch } from 'vue'
import { confirmState, settleConfirm } from '../composables/useConfirm.js'

const boxEl = ref(null)
const cancelBtn = ref(null)

/** 打开时把焦点交给「取消」，并把背景内容设为 inert */
watch(confirmState, async (req) => {
  const app = document.getElementById('app')
  if (req) {
    await nextTick()
    cancelBtn.value?.focus()
    if (app) app.setAttribute('inert', '')
  } else if (app) {
    app.removeAttribute('inert')
  }
})

function accept () {
  settleConfirm(true)
}

function cancel () {
  settleConfirm(false)
}

/** Esc 取消；Tab 在弹窗内循环，不允许跑到背景 */
function onKeydown (e) {
  if (e.key === 'Escape') {
    e.preventDefault()
    cancel()
    return
  }
  if (e.key !== 'Tab') return
  const focusable = boxEl.value?.querySelectorAll('button')
  if (!focusable || !focusable.length) return
  const first = focusable[0]
  const last = focusable[focusable.length - 1]
  if (e.shiftKey && document.activeElement === first) {
    e.preventDefault()
    last.focus()
  } else if (!e.shiftKey && document.activeElement === last) {
    e.preventDefault()
    first.focus()
  }
}
</script>

<style scoped lang="scss">
.cfm {
  position: fixed;
  inset: 0;
  z-index: 1300;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.cfm__mask {
  position: absolute;
  inset: 0;
  background-color: rgba(20, 24, 32, 0.42);
  backdrop-filter: blur(3px);
  animation: cfmFade 0.16s var(--ease) both;
}

.cfm__box {
  position: relative;
  width: min(440px, 100%);
  padding: 22px 24px 20px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xl);
  animation: cfmRise 0.2s var(--ease-out) both;
}

.cfm__head {
  display: flex;
  align-items: center;
  gap: 11px;
  margin-bottom: 10px;
}

.cfm__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 34px;
  height: 34px;
  border-radius: 50%;

  svg {
    width: 19px;
    height: 19px;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.9;
    stroke-linecap: round;
    stroke-linejoin: round;
  }

  &--default {
    color: var(--c-primary);
    background-color: var(--c-primary-soft);
  }

  &--danger {
    color: var(--c-danger);
    background-color: var(--c-danger-soft);
  }
}

.cfm__title {
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--fs-h3);
  font-weight: 600;
  color: var(--c-text);
}

.cfm__message {
  margin: 0 0 6px;
  font-size: var(--fs-body);
  line-height: 1.65;
  color: var(--c-text);
  text-wrap: pretty;
}

.cfm__detail {
  margin: 0 0 4px;
  padding: 9px 12px;
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
  background-color: var(--c-surface-sunken);
  border-radius: var(--radius-sm);
}

.cfm__acts {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 18px;
}

@keyframes cfmFade {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes cfmRise {
  from { opacity: 0; transform: translateY(10px) scale(0.98); }
  to { opacity: 1; transform: none; }
}

@media (prefers-reduced-motion: reduce) {
  .cfm__mask,
  .cfm__box {
    animation-duration: 0.001ms;
  }
}
</style>
