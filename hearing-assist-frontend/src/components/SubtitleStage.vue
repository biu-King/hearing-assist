<template>
  <section class="stage" aria-label="大屏字幕版">
    <!-- 顶栏：品牌 + 状态 + 用户 -->
    <header class="stage-top">
      <BrandMark :kicker="BRAND.kicker" tone="dark" size="sm" />

      <div class="stage-top__right">
        <span class="pill" :class="hasText ? 'pill--live' : 'pill--idle'">
          <span class="pill__dot" aria-hidden="true"></span>
          {{ hasText ? '已就绪' : '待录音' }}
        </span>
        <span class="stage-top__user">{{ username }}</span>
      </div>
    </header>

    <!-- 中央字幕区 -->
    <div class="stage-body">
      <!-- 巨字字幕 -->
      <p
        v-if="transcript"
        :key="`t-${activeId || 0}-${transcript.length}`"
        class="stage-caption"
        :style="{ fontSize: captionSize }"
      >
        {{ transcript }}
      </p>

      <!-- 空态：与工作台同一条波形，只是放大了三倍 -->
      <div v-else class="stage-empty">
        <span class="stage-empty__wave" aria-hidden="true">
          <SoundWave :bars-count="9" size="xl" />
        </span>
        <p class="stage-empty__title">大屏字幕已就绪</p>
        <p class="stage-empty__hint">
          点击下方麦克风开始录音，识别结果会以超大字体呈现在这里，方便对面与您一同阅读。
        </p>
      </div>

      <!-- 要点条：一句话概述 + 关键信息 -->
      <div v-if="summary" class="stage-meta">
        <p v-if="summary.summary" class="stage-meta__lead">{{ summary.summary }}</p>

        <ul class="stage-chips">
          <li v-if="hasVal(summary.time)" class="chip">
            <span class="chip__k">时间</span><span class="chip__v">{{ summary.time }}</span>
          </li>
          <li v-if="hasVal(summary.place)" class="chip">
            <span class="chip__k">地点</span><span class="chip__v">{{ summary.place }}</span>
          </li>
          <li v-if="hasVal(summary.key_request)" class="chip chip--accent">
            <span class="chip__k">核心诉求</span><span class="chip__v">{{ summary.key_request }}</span>
          </li>
        </ul>

        <p v-if="todos.length || replies.length" class="stage-meta__extra">
          <span v-if="todos.length">待办 {{ todos.length }} 项</span>
          <span v-if="todos.length && replies.length" class="stage-meta__sep">·</span>
          <span v-if="replies.length">回复建议 {{ replies.length }} 条</span>
          <span class="stage-meta__tip">（详细内容请切换回「正常字幕版」查看）</span>
        </p>

        <!-- F2：大屏是对着对方的那一屏，确认按钮就该长在这里。
             按钮比正常版更大，隔着一张桌子也能看清、按得准。 -->
        <div v-if="recordId" class="stage-confirm" role="group" aria-label="请对方确认要点">
          <p class="stage-confirm__label">请对方确认</p>
          <div class="stage-confirm__btns">
            <button
              v-for="opt in CONFIRM_OPTIONS"
              :key="opt.value"
              class="stage-confirm__btn"
              :class="`stage-confirm__btn--${opt.value.toLowerCase()}`"
              :aria-pressed="confirmResult === opt.value"
              type="button"
              @click="$emit('confirm', opt.value)"
            >
              {{ opt.label }}
            </button>
          </div>
          <p class="stage-confirm__done" aria-live="polite">
            {{ confirmLabel ? `已记录：对方选了「${confirmLabel}」` : '对方看完后点一个，结果会存档' }}
          </p>
        </div>
      </div>
    </div>

    <!-- 底部控制坞 -->
    <footer class="stage-dock">
      <div class="stage-dock__nav">
        <button class="dockbtn" type="button" :disabled="!items.length" @click="$emit('older')">
          <svg class="dockbtn__ico" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M14 6.5 8.5 12 14 17.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          更早
        </button>
        <span class="stage-dock__count">{{ counterText }}</span>
        <button class="dockbtn" type="button" :disabled="!items.length" @click="$emit('newer')">
          更新
          <svg class="dockbtn__ico" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M10 6.5 15.5 12 10 17.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </button>
      </div>

      <div class="stage-dock__rec">
        <RecorderPanel
          variant="stage"
          :disabled="disabled"
          @success="$emit('success', $event)"
        />
      </div>

      <div class="stage-dock__side">
        <button class="dockbtn dockbtn--ghost" type="button" @click="$emit('switch')">
          <svg class="dockbtn__ico" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M9 6.5 3.5 12 9 17.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
            <path d="M3.5 12H15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
          </svg>
          退出大屏
        </button>
      </div>
    </footer>

    <p class="stage-foot">按 Esc 可退出大屏 · 识别结果可能存在误差，请以对方原话为准</p>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted } from 'vue'
import RecorderPanel from './RecorderPanel.vue'
import BrandMark from './BrandMark.vue'
import SoundWave from './SoundWave.vue'
import { BRAND } from '../data/brand.js'

const props = defineProps({
  /** 当前识别原文 */
  transcript: { type: String, default: '' },
  /** 结构化摘要对象 */
  summary: { type: Object, default: null },
  /** 历史记录列表（按时间倒序） */
  items: { type: Array, default: () => [] },
  /** 当前高亮记录ID */
  activeId: { type: Number, default: null },
  /** 未同意隐私说明时禁用录音 */
  disabled: { type: Boolean, default: false },
  /** 当前用户名 */
  username: { type: String, default: '' },
  /** 当前展示的记录 ID；没有记录时不显示确认条 */
  recordId: { type: Number, default: null },
  /** 已落库的确认结果：YES / NO / PARTIAL */
  confirmResult: { type: String, default: '' }
})

const emit = defineEmits(['success', 'select', 'older', 'newer', 'switch', 'confirm'])

/** 确认三选项：与正常版同源文案，避免两处说法不一致 */
const CONFIRM_OPTIONS = [
  { value: 'YES', label: '是' },
  { value: 'NO', label: '否' },
  { value: 'PARTIAL', label: '部分' }
]

const CONFIRM_LABEL = { YES: '是', NO: '否', PARTIAL: '部分' }

const confirmLabel = computed(() => CONFIRM_LABEL[props.confirmResult] || '')

const hasText = computed(() => props.transcript.trim() !== '')

const todos = computed(() => normalizeList(props.summary && props.summary.todos))
const replies = computed(() => normalizeList(props.summary && props.summary.reply_suggestions))

/** 巨字自适应：字数越多字号越小，保证不溢出且尽量大 */
const captionSize = computed(() => {
  const n = props.transcript.length
  if (n <= 20) return 'clamp(56px, 9vw, 150px)'
  if (n <= 50) return 'clamp(44px, 6.4vw, 112px)'
  if (n <= 90) return 'clamp(36px, 4.6vw, 80px)'
  return 'clamp(30px, 3.4vw, 60px)'
})

/** 右侧计数：第几条 / 共几条 */
const counterText = computed(() => {
  const total = props.items.length
  if (!total) return '暂无记录'
  const idx = props.items.findIndex((it) => it.id === props.activeId)
  return idx < 0 ? `共 ${total} 条` : `第 ${total - idx} / ${total} 条`
})

function normalizeList (raw) {
  if (!Array.isArray(raw)) return []
  return raw.map((v) => String(v)).filter((v) => v.trim() !== '')
}

function hasVal (v) {
  return v != null && String(v).trim() !== ''
}

/** Esc 退出大屏（无障碍快捷键） */
function onKeydown (e) {
  if (e.key === 'Escape') emit('switch')
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<style scoped lang="scss">
.stage {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-height: 100vh;
  padding: 22px clamp(18px, 3vw, 44px) 26px;
  color: var(--stage-text);
  background-color: var(--stage-bg);
  /* 暖黑底 + 单一香槟金聚光 + 边缘压暗（聚焦中央字幕） */
  background-image:
    radial-gradient(140% 120% at 50% 42%, transparent 48%, rgba(0, 0, 0, 0.5) 100%),
    radial-gradient(1200px 620px at 50% -12%, rgba(91, 141, 255, 0.14) 0%, transparent 62%),
    radial-gradient(900px 560px at 100% 108%, rgba(91, 141, 255, 0.07) 0%, transparent 60%);
}

/* ---------- 顶栏 ---------- */
.stage-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  flex-wrap: wrap;

  &__right {
    display: flex;
    align-items: center;
    gap: 16px;
    flex-wrap: wrap;
  }

  &__user {
    font-size: var(--fs-small);
    font-weight: 600;
    letter-spacing: 0.5px;
    color: var(--stage-text-sub);
  }
}

.pill {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 8px 18px;
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 1px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--stage-border);

  &__dot {
    width: 12px;
    height: 12px;
    border-radius: 50%;
    background-color: currentColor;
  }

  &--live {
    color: var(--stage-primary);
    border-color: var(--stage-primary);

    .pill__dot {
      animation: pulseRingDot 1.6s ease-out infinite;
      box-shadow: 0 0 0 0 currentColor;
    }
  }

  &--idle {
    color: var(--stage-text-sub);
  }
}

@keyframes pulseRingDot {
  0% { box-shadow: 0 0 0 0 rgba(91, 141, 255, 0.55); }
  100% { box-shadow: 0 0 0 14px rgba(91, 141, 255, 0); }
}

/* ---------- 中央字幕 ---------- */
.stage-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 26px;
  text-align: center;
  padding: 12px 0;
}


.stage-caption {
  max-width: 20ch;
  margin: 0;
  font-weight: 700;
  line-height: 1.24;
  letter-spacing: 1px;
  color: #ffffff;
  text-wrap: balance;
  text-shadow: 0 6px 44px rgba(91, 141, 255, 0.20);
  animation: captionIn 0.42s cubic-bezier(0.22, 1, 0.36, 1) both;
}

@keyframes captionIn {
  from {
    opacity: 0;
    transform: translateY(18px) scale(0.98);
    filter: blur(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
    filter: blur(0);
  }
}

.stage-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  max-width: 760px;

  &__wave {
    color: var(--stage-primary);
    margin-bottom: 14px;
  }

  &__title {
    font-size: 40px;
    font-weight: 700;
    color: var(--stage-text);
  }

  &__hint {
    font-size: var(--fs-body);
    line-height: 1.7;
    color: var(--stage-text-sub);
  }
}

.stage-meta {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  width: min(1100px, 100%);

  &__lead {
    font-size: var(--fs-large);
    font-weight: 600;
    line-height: 1.5;
    color: #a9b5c8;
    text-wrap: balance;
  }

  &__extra {
    font-size: var(--fs-small);
    font-weight: 600;
    color: var(--stage-text-sub);
  }

  &__sep {
    margin: 0 8px;
  }

  &__tip {
    margin-left: 10px;
    font-weight: 500;
    opacity: 0.78;
  }
}

/* F2 大屏确认条：深色底上用实心大按钮，对方不用凑近看 */
.stage-confirm {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  margin-top: 4px;

  &__label {
    font-size: var(--fs-body);
    font-weight: 700;
    letter-spacing: 0.08em;
    color: var(--stage-text-sub);
  }

  &__btns {
    display: grid;
    grid-template-columns: repeat(3, minmax(120px, 1fr));
    gap: 16px;
    width: min(720px, 100%);
  }

  &__btn {
    min-height: 76px;
    font-size: clamp(22px, 2vw, 32px);
    font-weight: 700;
    color: var(--stage-text);
    background-color: var(--stage-surface-2);
    border: 2px solid var(--stage-border);
    border-radius: var(--radius-lg);
    cursor: pointer;
    transition: transform 0.12s var(--ease-out), background-color 0.16s, border-color 0.16s;

    &:hover {
      border-color: #ffffff;
    }

    &:active {
      transform: scale(0.97);
    }

    &[aria-pressed='true'] {
      color: #0b1220;
      border-color: transparent;
    }

    &--yes[aria-pressed='true'] { background-color: #34d399; }
    &--no[aria-pressed='true'] { background-color: #f87171; }
    &--partial[aria-pressed='true'] { background-color: #fbbf24; }
  }

  &__done {
    font-size: var(--fs-small);
    font-weight: 600;
    color: var(--stage-text-sub);
  }
}

.stage-chips {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  padding: 12px 22px;
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--stage-text);
  background-color: var(--stage-surface-2);
  border: 1px solid var(--stage-border);
  border-radius: var(--radius-pill);
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.24);

  &__k {
    color: var(--stage-text-sub);
    font-weight: 600;
  }

  &__v {
    color: var(--stage-text);
    font-weight: 600;
  }

  &--accent {
    background-color: rgba(91, 141, 255, 0.14);
    border-color: rgba(91, 141, 255, 0.45);

    .chip__k { color: rgba(160, 195, 255, 0.85); }
    .chip__v { color: #dbe7ff; }
  }
}

/* ---------- 底部控制坞 ---------- */
.stage-dock {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  gap: 18px;
  padding: 16px 22px;
  background-color: rgba(11, 15, 26, 0.82);
  backdrop-filter: blur(20px) saturate(1.15);
  border: 1px solid var(--stage-border);
  border-radius: var(--radius-xl);
  box-shadow: 0 20px 50px rgba(0, 0, 0, 0.5);

  &__nav {
    display: flex;
    align-items: center;
    gap: 14px;
    justify-self: start;
  }

  &__rec {
    justify-self: center;
  }

  &__side {
    justify-self: end;
  }

  &__count {
    font-family: var(--font-num);
    font-size: var(--fs-small);
    font-weight: 600;
    letter-spacing: 1px;
    color: var(--stage-text-sub);
    white-space: nowrap;
  }
}

.dockbtn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 54px;
  padding: 0 20px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--stage-text);
  background-color: var(--stage-surface-2);
  border: 1px solid var(--stage-border);
  border-radius: var(--radius-pill);
  cursor: pointer;
  white-space: nowrap;
  transition: transform 0.12s ease, border-color 0.18s ease, background-color 0.18s ease;

  &__ico {
    width: 18px;
    height: 18px;
    flex: none;
  }

  &:hover:not(:disabled) {
    border-color: rgba(91, 141, 255, 0.55);
    background-color: rgba(91, 141, 255, 0.14);
  }

  &:active:not(:disabled) {
    transform: translateY(1px);
  }

  &:disabled {
    opacity: 0.4;
    cursor: not-allowed;
  }

  &--ghost {
    color: var(--stage-primary);
    border-color: var(--stage-primary);
    background-color: transparent;
  }
}

.stage-foot {
  font-size: 15px;
  color: var(--stage-text-sub);
  text-align: center;
}

@media (max-width: 980px) {
  .stage-dock {
    grid-template-columns: 1fr;
    justify-items: center;
    gap: 14px;

    &__nav,
    &__rec,
    &__side {
      justify-self: center;
    }
  }
  .stage-caption {
    max-width: 100%;
  }
}
</style>