<template>
  <div class="guide" role="dialog" aria-modal="true" aria-labelledby="guide-title">
    <div class="guide__box">
      <header class="guide__head">
        <span class="guide__badge">使用引导</span>
        <h2 id="guide-title" class="guide__title">三步开始无障碍沟通</h2>
        <p class="guide__lead">{{ BRAND.slogan }}</p>
      </header>

      <ol class="steps">
        <li v-for="s in steps" :key="s.no" class="step-item">
          <span class="step-item__no" aria-hidden="true">{{ s.no }}</span>
          <div class="step-item__body">
            <h3 class="step-item__title">{{ s.title }}</h3>
            <p class="step-item__text">{{ s.text }}</p>
          </div>
        </li>
      </ol>

      <p class="guide__tip">
        小贴士：嘈杂环境里点右上角「大字模式」，当前原话会放到最大；再点「返回标准版」或按 Esc 即可退出。
      </p>

      <div class="guide__actions">
        <button class="btn" type="button" @click="$emit('close')">我知道啦，开始使用</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { BRAND } from '../data/brand.js'

defineEmits(['close'])

/** 三步引导文案 */
const steps = [
  {
    no: '①',
    title: '让对方说话，录下来',
    text: '在左栏点「开始录音」，对方说完后再点一次停止。系统会自动识别语音并提炼要点。'
  },
  {
    no: '②',
    title: '看中间的大字要点',
    text: '原文、时间、地点、核心诉求、待办和可用的回复建议，都会以大字卡片显示出来。'
  },
  {
    no: '③',
    title: '把您想说的话说给对方听',
    text: '在「我说给对方听」里打字或选一句常用语，点「朗读」即可外放给对方听，也可以直接「采用」一条回复建议。'
  }
]
</script>

<style scoped lang="scss">
.guide {
  position: fixed;
  inset: 0;
  z-index: 130;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background-color: rgba(24, 20, 16, 0.55);
  backdrop-filter: blur(6px);
  animation: riseIn 0.25s ease both;
}

.guide__box {
  display: flex;
  flex-direction: column;
  gap: 22px;
  width: min(760px, 100%);
  max-height: 90vh;
  padding: 36px;
  overflow-y: auto;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xl);
  /* 顶部一道墨线，像书刊的刊头横规 */
  border-top: 3px solid var(--c-text);
}

.guide__head {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* 标签：方角小字签，不用药丸 */
.guide__badge {
  align-self: flex-start;
  padding: 3px 11px;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  font-weight: 600;
  letter-spacing: 0.16em;
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
  border-radius: var(--radius-pill);
}

.guide__title {
  font-family: var(--font-display);
  font-size: var(--fs-h1);
  font-weight: 600;
  letter-spacing: 0.01em;
  line-height: 1.25;
  color: var(--c-text);
}

.guide__lead {
  font-size: var(--fs-body);
  font-weight: 500;
  line-height: 1.75;
  color: var(--c-text-sub);
  text-wrap: pretty;
}

/* 三步引导：编辑式条目行，不装卡片 */
.steps {
  display: flex;
  flex-direction: column;
  gap: 0;
  margin: 0;
  padding: 0;
  list-style: none;
  border-top: 1px solid var(--c-border);
}

.step-item {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 16px 18px;
  background-color: var(--c-surface-sunken);
  border: 0;
  border-radius: var(--radius);

  /* 步骤序号：圆形序号。
     原来是方框描边，看着像表格的行号；
     改成圆之后，三个步骤在视觉上成为"一串"，顺序感更强。 */
  &__no {
    flex: 0 0 auto;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 30px;
    height: 30px;
    margin-top: 2px;
    font-family: var(--font-num);
    font-size: var(--fs-small);
    font-weight: 700;
    color: #ffffff;
    background-color: var(--c-primary-btn);
    border: 0;
    border-radius: 50%;
  }

  &__body {
    display: flex;
    flex-direction: column;
    gap: 5px;
    min-width: 0;
  }

  &__title {
    font-family: var(--font-display);
    font-size: var(--fs-h3);
    font-weight: 600;
    color: var(--c-text);
  }

  &__text {
    font-size: var(--fs-small);
    line-height: 1.75;
    color: var(--c-text-sub);
  }
}

.guide__tip {
  padding: 12px 16px;
  font-size: var(--fs-small);
  font-weight: 500;
  line-height: 1.75;
  color: var(--c-text-sub);
  background-color: var(--c-surface-sunken);
  border: 0;
  border-left: 3px solid var(--c-signal);
  border-radius: var(--radius);
}

.guide__actions {
  display: flex;
  justify-content: flex-end;
  gap: 14px;
}

@media (max-width: 640px) {
  .guide__box {
    padding: 24px 20px;
  }

  .step-item {
    padding: 14px 14px;
    gap: 12px;
  }
}
</style>
