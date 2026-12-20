<template>
  <div v-if="open" class="qh" role="dialog" aria-modal="true" aria-labelledby="qh-title">
    <div class="qh__mask" @click="close"></div>
    <div class="qh__panel">
      <header class="qh__bar">
        <h2 id="qh-title" class="qh__title">求助短语</h2>
        <button ref="closeBtn" class="qh__close" type="button" aria-label="关闭求助短语" @click="close">×</button>
      </header>

      <p class="qh__lead">点一下即可大字显示并朗读给对方听。</p>

      <div class="qh__list">
        <button
          v-for="(p, i) in PHRASES"
          :key="i"
          class="qh__phrase"
          :class="{ 'qh__phrase--active': activeIndex === i }"
          type="button"
          @click="pick(i)"
        >
          <span class="qh__phrase-ico" aria-hidden="true">
            <svg viewBox="0 0 24 24">
              <path d="M4.5 9.4h3.1L11.2 6.2v11.6L7.6 14.6H4.5z" />
              <path d="M15 9.6a3.6 3.6 0 0 1 0 4.8" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
            </svg>
          </span>
          {{ p }}
        </button>
      </div>

      <p v-if="speakingText" class="qh__now" aria-live="polite">{{ speakingText }}</p>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { speakSmart, stopSpeaking } from '../utils/speech.js'

const props = defineProps({
  open: { type: Boolean, default: false }
})
const emit = defineEmits(['update:open'])

/** F6 一键求助短语：三句话覆盖「说明听力」「请求书写」「紧急求助」 */
const PHRASES = [
  '我听力不好，请说慢一点，或者写给我看，谢谢。',
  '请把重要内容写下来给我，谢谢。',
  '我需要帮助，请帮我拨打 110 或 120，谢谢。'
]

const activeIndex = ref(-1)
const speakingText = ref('')
const closeBtn = ref(null)

/** 点短语：选中 + 大字显示 + 朗读 */
function pick (i) {
  activeIndex.value = i
  speakingText.value = PHRASES[i]
  speakSmart(PHRASES[i], { voice: 'female', speed: 'slow', browserRate: 0.9, source: 'talkback' })
}

function close () {
  stopSpeaking()
  emit('update:open', false)
}

function onKeydown (e) {
  if (e.key === 'Escape') close()
}

watch(() => props.open, async (v) => {
  if (v) {
    activeIndex.value = -1
    speakingText.value = ''
    document.addEventListener('keydown', onKeydown)
    await nextTick()
    closeBtn.value && closeBtn.value.focus()
  } else {
    document.removeEventListener('keydown', onKeydown)
    stopSpeaking()
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onKeydown)
  stopSpeaking()
})
</script>

<style scoped lang="scss">
.qh {
  position: fixed;
  inset: 0;
  z-index: 120;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;

  &__mask {
    position: absolute;
    inset: 0;
    background-color: rgba(11, 18, 32, 0.72);
  }

  &__panel {
    position: relative;
    width: min(680px, 100%);
    max-height: 92vh;
    overflow-y: auto;
    padding: 24px 26px 26px;
    background-color: var(--c-surface);
    border-radius: var(--radius-lg);
    box-shadow: 0 20px 60px rgba(0, 0, 0, 0.32);
  }

  &__bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  &__title {
    margin: 0;
    font-size: 22px;
    font-weight: 800;
    color: var(--c-text);
  }

  &__close {
    width: 40px;
    height: 40px;
    font-size: 26px;
    line-height: 1;
    color: var(--c-text-sub);
    background-color: transparent;
    border: 0;
    border-radius: 50%;
    cursor: pointer;

    &:hover {
      background-color: var(--c-surface-sunken);
    }
  }

  &__lead {
    margin: 10px 0 16px;
    font-size: 15px;
    color: var(--c-text-sub);
  }

  &__list {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  &__phrase {
    display: flex;
    align-items: center;
    gap: 12px;
    width: 100%;
    min-height: 68px;
    padding: 14px 18px;
    font-size: 20px;
    font-weight: 700;
    line-height: 1.5;
    text-align: left;
    color: var(--c-text);
    background-color: var(--c-surface-sunken);
    border: 2px solid var(--c-border);
    border-radius: var(--radius-md, 12px);
    cursor: pointer;
    transition: border-color 0.16s, background-color 0.16s, transform 0.12s;

    &:hover {
      border-color: var(--c-primary);
    }

    &:active {
      transform: scale(0.98);
    }

    &--active {
      background-color: var(--c-primary-soft);
      border-color: var(--c-primary);
    }
  }

  &__phrase-ico {
    flex: none;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 40px;
    height: 40px;
    color: var(--c-primary);
    background-color: #ffffff;
    border-radius: 50%;

    svg {
      width: 22px;
      height: 22px;
      fill: currentColor;
    }
  }

  &__now {
    margin: 16px 0 0;
    padding: 14px 16px;
    font-size: 20px;
    font-weight: 700;
    line-height: 1.5;
    color: var(--c-text);
    background-color: var(--c-primary-soft);
    border-left: 3px solid var(--c-primary);
    border-radius: var(--radius-sm, 8px);
  }
}
</style>
