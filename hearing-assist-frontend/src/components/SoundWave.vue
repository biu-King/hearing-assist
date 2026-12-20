<template>
  <span
    class="sw"
    :class="[`sw--${size}`, { 'sw--static': !animated }]"
    :style="{ '--sw-bars': bars.length }"
    aria-hidden="true"
  >
    <span
      v-for="(h, i) in bars"
      :key="i"
      class="sw__bar"
      :style="{
        height: h + '%',
        animationDuration: durations[i] + 's',
        animationDelay: '-' + delays[i] + 's'
      }"
    />
  </span>
</template>

<script setup>
import { computed } from 'vue'

/**
 * 声波标（品牌标识 / 录音态 / 空态共用）。
 *
 * 为什么单独抽成组件：
 *   大屏字幕版里那条会起伏的波形，用户在截图里一眼就记住了。
 *   它不该只属于大屏——顶栏品牌标、加载态、空态都应该是同一条波形，
 *   否则同一产品在不同页面上像两个东西。
 *
 * 为什么高度写死成比例数组、动画只做 scaleY：
 *   1) 静态时要能看出「波形」轮廓（两端低、中间高），不能是一排等高的柱子；
 *   2) 动画改 height 会触发重排，录音时这条波形跟着电平高频变化会掉帧，
 *      transform 走合成层，稳在 60fps。
 */
const props = defineProps({
  /** 条数：5(顶栏) | 7 | 9(大空态) */
  barsCount: { type: Number, default: 5 },
  /** 尺寸：xs(16) sm(22) md(30) lg(44) xl(76) */
  size: { type: String, default: 'md' },
  /** 是否播放动画；false 时保留静态波形轮廓 */
  animated: { type: Boolean, default: true }
})

/** 三种预设轮廓：两端低、中间高，带轻微不规则，像人的说话音量 */
const SHAPES = {
  5: [38, 66, 100, 72, 46],
  7: [30, 52, 78, 100, 82, 58, 34],
  9: [26, 44, 66, 88, 100, 90, 68, 46, 28]
}

const bars = computed(() => SHAPES[props.barsCount] || SHAPES[5])

/* 每根条的周期与相位都错开：
   统一节奏会读成「机械跳动」，错开之后才像真实声音的起伏。
   相位用负延迟给，进场那一刻就已经处在波形中间，不会齐刷刷从底开始。 */
const durations = computed(() => bars.value.map((_, i) => 0.78 + ((i * 7) % 5) * 0.11))
const delays = computed(() => bars.value.map((_, i) => +(i * 0.13).toFixed(2)))
</script>

<style scoped lang="scss">
.sw {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 3px;
  height: 24px;
  color: inherit;
}

.sw__bar {
  display: block;
  width: 3px;
  border-radius: var(--radius-pill);
  background-color: currentColor;
  transform-origin: center;
  animation-name: swWave;
  animation-timing-function: ease-in-out;
  animation-iteration-count: infinite;
}

@keyframes swWave {
  0%,
  100% {
    transform: scaleY(0.32);
    opacity: 0.72;
  }
  50% {
    transform: scaleY(1);
    opacity: 1;
  }
}

/* ---------- 尺寸：条宽与间距同步缩放，比例才不会变形 ---------- */
.sw--xs {
  height: 16px;
  gap: 2px;

  .sw__bar { width: 2px; }
}

.sw--sm {
  height: 22px;
  gap: 2.5px;

  .sw__bar { width: 2.5px; }
}

.sw--md {
  height: 30px;
}

.sw--lg {
  height: 44px;
  gap: 4px;

  .sw__bar { width: 4px; }
}

.sw--xl {
  height: 76px;
  gap: 6px;

  .sw__bar { width: 6px; }
}

/* 静态：保留轮廓，不跳动（用于避免一屏里到处都是动画） */
.sw--static .sw__bar {
  animation: none;
  transform: none;
  opacity: 0.9;
}
</style>
