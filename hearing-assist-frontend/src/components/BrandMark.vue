<template>
  <div class="brandmark" :class="[`brandmark--${tone}`, `brandmark--${size}`]">
    <!-- 声波标：一条会呼吸的波形。
         大屏字幕版里用户最先记住的就是这条起伏的波形，
         这里让它在正常屏幕的顶栏也是同一条——同一个产品不该长两个样子。 -->
    <span class="brandmark__mark" aria-hidden="true">
      <SoundWave :bars-count="5" :size="size === 'sm' ? 'xs' : 'sm'" />
    </span>

    <div class="brandmark__text">
      <p v-if="kicker" class="brandmark__kicker">{{ kicker }}</p>
      <h1 class="brandmark__title">{{ name }}</h1>
      <p v-if="subtitle" class="brandmark__sub">{{ subtitle }}</p>
    </div>
  </div>
</template>

<script setup>
import { BRAND } from '../data/brand.js'
import SoundWave from './SoundWave.vue'

/**
 * 统一的品牌标识（声波标 + 产品名 + 可选英文标识 / 副标题）。
 * 三处界面复用同一组件，确保品牌视觉与文案完全一致。
 */
defineProps({
  /** 产品名 */
  name: { type: String, default: BRAND.name },
  /** 英文标识，留空则不显示 */
  kicker: { type: String, default: '' },
  /** 副标题（中文小字），留空则不显示 */
  subtitle: { type: String, default: '' },
  /** 色调：light(浅底页面) | dark(深色舞台 / 登录页品牌区) */
  tone: { type: String, default: 'light' },
  /** 尺寸：sm(大屏顶栏) | md(登录页) | lg(工作台顶栏) */
  size: { type: String, default: 'lg' }
})
</script>

<style scoped lang="scss">
.brandmark {
  display: flex;
  align-items: center;
  gap: 14px;

  /* 声波标：浅蓝圆角底 + 波形。
     原来是用一条竖线做版面锚点，方角、冷硬；
     改成柔和的圆角底之后，品牌区成为整页最「圆」的一处，
     与顶栏、面板的圆角语言一致。 */
  &__mark {
    flex: 0 0 auto;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 42px;
    height: 42px;
    color: var(--c-primary);
    background-color: var(--c-primary-soft);
    border-radius: var(--radius);
    transition: background-color var(--dur) var(--ease), transform var(--dur) var(--ease);
  }

  &:hover &__mark {
    background-color: #dde9ff;
    transform: scale(1.04);
  }

  &__text {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
  }

  /* 英文标识：等宽小字 + 宽字距，像刊物的版权行 */
  &__kicker {
    font-family: var(--font-num);
    font-size: var(--fs-tiny);
    font-weight: 500;
    letter-spacing: 0.22em;
    text-transform: uppercase;
    opacity: 0.85;
  }

  /* 产品名：宋体大字，这是全站最重要的一次字体切换 */
  &__title {
    font-family: var(--font-display);
    font-weight: 600;
    letter-spacing: 0.02em;
    line-height: 1.25;
  }

  &__sub {
    font-size: var(--fs-small);
    font-weight: 500;
    letter-spacing: 0.04em;
  }
}

/* ---------- 尺寸 ---------- */
.brandmark--lg {
  .brandmark__mark {
    width: 50px;
    height: 50px;
  }

  .brandmark__title {
    font-size: var(--fs-h1);
  }
}

.brandmark--md {
  .brandmark__mark {
    width: 46px;
    height: 46px;
  }

  .brandmark__title {
    font-size: var(--fs-h2);
  }
}

.brandmark--sm {
  gap: 11px;

  .brandmark__mark {
    width: 34px;
    height: 34px;
    border-radius: var(--radius-sm);
  }

  .brandmark__title {
    font-size: var(--fs-h3);
  }
}

/* ---------- 色调 ---------- */
.brandmark--light {
  .brandmark__mark {
    color: var(--c-primary);
    background-color: var(--c-primary-soft);
  }

  .brandmark__kicker {
    color: var(--c-text-sub);
  }

  .brandmark__title {
    color: var(--c-text);
  }

  .brandmark__sub {
    color: var(--c-text-sub);
  }
}

.brandmark--dark {
  .brandmark__mark {
    color: var(--stage-primary);
    background-color: rgba(91, 141, 255, 0.14);
  }

  .brandmark__kicker {
    color: var(--stage-text-sub);
  }

  .brandmark__title {
    color: var(--stage-text);
  }

  .brandmark__sub {
    color: var(--stage-text-sub);
  }
}
</style>
