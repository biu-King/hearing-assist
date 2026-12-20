<template>
  <!--
    轻提示容器。
    放在 body 末尾（App.vue 根节点内），fixed 定位在右上角，
    不参与布局、不遮挡任何可点区域。

    为什么用 role="status"：
      读屏器会以「非打断」方式朗读 —— 对这个系统很重要，
      用户开着读屏录音时，不该被一条「已保存」打断。
      错误级别单独用 role="alert"，那条需要优先播报。
  -->
  <div class="toast-host" aria-label="操作提示">
    <TransitionGroup
      name="toast"
      tag="div"
      class="toast-host__list"
    >
      <div
        v-for="t in toastState"
        :key="t.id + '-' + t.key"
        class="toast"
        :class="`toast--${t.type}`"
        :role="t.type === 'error' ? 'alert' : 'status'"
        :aria-live="t.type === 'error' ? 'assertive' : 'polite'"
      >
        <span class="toast__icon" aria-hidden="true">
          <!-- 成功：对勾 -->
          <svg v-if="t.type === 'success'" viewBox="0 0 24 24">
            <path d="M5.5 12.4 10 16.8 18.5 7.6" />
          </svg>
          <!-- 错误：叉 -->
          <svg v-else-if="t.type === 'error'" viewBox="0 0 24 24">
            <path d="M7 7l10 10M17 7L7 17" />
          </svg>
          <!-- 警告：感叹号 -->
          <svg v-else-if="t.type === 'warn'" viewBox="0 0 24 24">
            <path d="M12 7.5v6" />
            <path d="M12 16.6v.3" />
          </svg>
          <!-- 信息：三个点 -->
          <svg v-else viewBox="0 0 24 24">
            <path d="M12 11v6" />
            <path d="M12 7.4v.3" />
          </svg>
        </span>

        <span class="toast__text">{{ t.message }}</span>

        <button
          class="toast__close"
          type="button"
          aria-label="关闭这条提示"
          @click="dismissToast(t.id)"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M7 7l10 10M17 7L7 17" />
          </svg>
        </button>
      </div>
    </TransitionGroup>
  </div>
</template>

<script setup>
import { dismissToast, toastState } from '../composables/useToast.js'
</script>

<style scoped lang="scss">
.toast-host {
  position: fixed;
  top: 18px;
  right: 18px;
  z-index: 1200;
  /* 容器不挡点击：只有提示本体可交互 */
  pointer-events: none;
}

.toast-host__list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: flex-end;
}

.toast {
  display: flex;
  align-items: center;
  gap: 10px;
  max-width: min(400px, 84vw);
  padding: 11px 12px 11px 14px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  /* 左侧 3px 语义色条：与全站分区色条同一套语言 */
  border-left-width: 3px;
  border-radius: var(--radius);
  box-shadow: var(--shadow-lg);
  pointer-events: auto;

  &__icon {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: none;
    width: 22px;
    height: 22px;
    border-radius: 50%;

    svg {
      width: 14px;
      height: 14px;
      fill: none;
      stroke: currentColor;
      stroke-width: 2.2;
      stroke-linecap: round;
      stroke-linejoin: round;
    }
  }

  &__text {
    flex: 1 1 auto;
    min-width: 0;
    font-size: var(--fs-small);
    font-weight: 600;
    line-height: 1.5;
    color: var(--c-text);
    text-wrap: pretty;
  }

  &__close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: none;
    width: 26px;
    height: 26px;
    padding: 0;
    color: var(--c-text-sub);
    background-color: transparent;
    border: 0;
    border-radius: var(--radius-sm);
    cursor: pointer;
    transition: background-color 0.14s var(--ease), color 0.14s var(--ease);

    svg {
      width: 13px;
      height: 13px;
      fill: none;
      stroke: currentColor;
      stroke-width: 2;
      stroke-linecap: round;
    }

    &:hover {
      color: var(--c-text);
      background-color: var(--c-surface-sunken);
    }
  }

  /* 四种级别：色条 + 图标底色，两个信号一起表达 */
  &--success {
    border-left-color: var(--c-accent);
    .toast__icon { color: var(--c-accent); background-color: var(--c-accent-soft); }
  }

  &--info {
    border-left-color: var(--c-primary);
    .toast__icon { color: var(--c-primary); background-color: var(--c-primary-soft); }
  }

  &--warn {
    border-left-color: var(--c-quartary);
    .toast__icon { color: var(--c-quartary-text); background-color: var(--c-quartary-soft); }
  }

  &--error {
    border-left-color: var(--c-danger-mark);
    .toast__icon { color: var(--c-danger); background-color: var(--c-danger-soft); }
  }
}

/* 进入：从右侧滑入并轻微下压，克制但有存在感 */
.toast-enter-active {
  transition: opacity 0.22s var(--ease-out), transform 0.22s var(--ease-out);
}

.toast-leave-active {
  transition: opacity 0.18s var(--ease), transform 0.18s var(--ease);
  position: absolute;
}

.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translateX(18px) scale(0.97);
}

/* 减弱动效：只保留淡入淡出 */
@media (prefers-reduced-motion: reduce) {
  .toast-enter-active,
  .toast-leave-active {
    transition-duration: 0.001ms;
  }
  .toast-enter-from,
  .toast-leave-to {
    transform: none;
  }
}
</style>
