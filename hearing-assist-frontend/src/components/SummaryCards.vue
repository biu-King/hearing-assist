<template>
  <section class="say" aria-labelledby="say-title">
    <h2 id="say-title" class="panel-title panel-title--say">
      <!-- 前缀用波形图标而非纯数字：形状本身能表意，
           大字屏上数字会被放大到很占地方，图标则更紧凑好辨 -->
      <span class="step step--say" aria-hidden="true">
        <svg viewBox="0 0 24 24">
          <path d="M12 4.5v3M12 10.5v3M12 16.5v3" />
          <path d="M7.5 8v8M16.5 8v8" />
          <path d="M4.5 10.5v3M19.5 10.5v3" />
        </svg>
      </span> 对方说
    </h2>

    <!-- 英雄卡：对方原话（全屏最核心的内容，字号最大） -->
    <article class="hero" :class="{ 'hero--empty': !transcript }">
      <p v-if="transcript" class="hero__text" aria-live="polite"><template v-for="(seg, i) in heroSegs" :key="`hl-${i}`"><mark v-if="seg.hit" class="hl">{{ seg.text }}</mark><template v-else>{{ seg.text }}</template></template></p>
      <template v-else>
        <span class="hero__icon" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v7A2.5 2.5 0 0 1 17.5 16H10l-4 4v-4H6.5A2.5 2.5 0 0 1 4 13.5z" />
          </svg>
        </span>
        <p class="hero__title">等待对方说话</p>
        <p class="hero__hint">点击下方「开始录音」，把对方说的话录下来，这里会以大字显示原文。</p>
      </template>
    </article>

    <!-- F2 一键确认闭环：把手机递给对方，让对方按一下是 / 否 / 部分。
         放在要点之后而不是藏在详情里——确认这个动作发生在「对方刚看完要点」的那一刻，
         位置一旦偏远，用户就懒得再翻回去按。 -->
    <div v-if="recordId" class="confirm" role="group" aria-label="请对方确认要点">
      <p class="confirm__label">请对方确认</p>
      <div class="confirm__btns">
        <button
          v-for="opt in CONFIRM_OPTIONS"
          :key="opt.value"
          class="confirm__btn"
          :class="`confirm__btn--${opt.value.toLowerCase()}`"
          :aria-pressed="confirmResult === opt.value"
          type="button"
          @click="$emit('confirm', opt.value)"
        >
          {{ opt.label }}
        </button>
      </div>
      <p class="confirm__hint" aria-live="polite">{{ confirmHint }}</p>
    </div>

    <!-- 要点提炼：识别完成后才有内容 -->
    <div v-if="summary" class="summary" aria-live="polite">
      <p class="say__sub">要点提炼</p>

      <div class="summary__body stagger">
        <!-- 一句话概述 -->
        <article v-if="summary.summary" class="card">
          <h3 class="card__label"><span class="card__tag card__tag--lead">概述</span> 一句话概述</h3>
          <p class="card__value">{{ summary.summary }}</p>
        </article>

      <div class="grid">
        <!-- 时间 -->
        <article class="card card--time">
          <h3 class="card__label">
            <span class="card__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <circle cx="12" cy="12" r="8.2" fill="none" stroke="currentColor" stroke-width="1.8" />
                <path d="M12 7.6V12l3 2" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              </svg>
            </span>
            时间
          </h3>
          <p class="card__value">{{ value(summary && summary.time) }}</p>
        </article>

        <!-- 地点 -->
        <article class="card card--place">
          <h3 class="card__label">
            <span class="card__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M12 21s6.2-5.6 6.2-10.2A6.2 6.2 0 0 0 5.8 10.8C5.8 15.4 12 21 12 21z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                <circle cx="12" cy="10.6" r="2.3" fill="none" stroke="currentColor" stroke-width="1.8" />
              </svg>
            </span>
            地点
          </h3>
          <p class="card__value">{{ value(summary && summary.place) }}</p>
        </article>

        <!-- 人物：仅当模型抽到人物角色时显示（任务书字段：时间/地点/人物/诉求/待办） -->
        <article v-if="hasPerson" class="card card--person">
          <h3 class="card__label">
            <span class="card__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <circle cx="12" cy="8.2" r="3.6" fill="none" stroke="currentColor" stroke-width="1.8" />
                <path d="M4.8 20c.8-3.6 3.6-5.6 7.2-5.6s6.4 2 7.2 5.6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              </svg>
            </span>
            人物
          </h3>
          <p class="card__value">{{ value(summary && summary.person) }}</p>
        </article>

        <!-- 核心诉求 -->
        <article class="card card--highlight">
          <h3 class="card__label">
            <span class="card__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M6 3.5V20.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                <path d="M6 5.2h11.5l-2.6 3.6 2.6 3.6H6z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
              </svg>
            </span>
            核心诉求
          </h3>
          <p class="card__value">{{ value(summary && summary.key_request) }}</p>
        </article>
      </div>

      <!-- 待办事项 -->
      <article class="card card--todo">
        <h3 class="card__label">
          <span class="card__ico" aria-hidden="true">
            <svg viewBox="0 0 24 24">
              <rect x="4.6" y="4.6" width="14.8" height="14.8" rx="3.4" fill="none" stroke="currentColor" stroke-width="1.8" />
              <path d="M8.4 12.2 11 14.8l5-5.4" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </span>
          待办事项
        </h3>
        <ul v-if="todos.length" class="list">
          <li v-for="(item, i) in todos" :key="`todo-${i}`" class="list__item">{{ item }}</li>
        </ul>
        <p v-else class="card__value card__value--muted">暂无待办</p>
      </article>

      <!-- 回复建议：可一键朗读给对方听，或采用到「我说给对方听」输入框 -->
      <article class="card card--reply">
        <h3 class="card__label">
          <span class="card__ico" aria-hidden="true">
            <svg viewBox="0 0 24 24">
              <path d="M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v7A2.5 2.5 0 0 1 17.5 16H10l-4 4v-4H6.5A2.5 2.5 0 0 1 4 13.5z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
            </svg>
          </span>
          可以这样回复
        </h3>
        <ul v-if="replies.length" class="list list--reply">
          <li v-for="(item, i) in replies" :key="`reply-${i}`" class="list__item reply-item">
            <span class="reply-item__text">{{ item }}</span>
            <span class="reply-item__acts">
              <button
                class="reply-btn"
                type="button"
                :aria-label="`朗读：${item}`"
                @click="speakReply(item, i)"
              >
                <svg v-if="speakingIndex === i" class="reply-btn__ico" viewBox="0 0 24 24" aria-hidden="true">
                  <rect x="7" y="7" width="10" height="10" rx="2.4" />
                </svg>
                <svg v-else class="reply-btn__ico" viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M4.5 9.4h3.1L11.2 6.2v11.6L7.6 14.6H4.5z" />
                  <path d="M15 9.6a3.6 3.6 0 0 1 0 4.8" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                </svg>
                {{ speakingIndex === i ? '停止' : '朗读' }}
              </button>
              <button class="reply-btn reply-btn--adopt" type="button" @click="$emit('adopt', item)">
                <svg class="reply-btn__ico" viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M10 6.5v9a3 3 0 0 0 3 3h5.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M13.5 8.5 10.5 6.5 13.5 4.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
                采用
              </button>
            </span>
          </li>
        </ul>
        <p v-else class="card__value card__value--muted">暂无建议</p>
      </article>
      </div>
    </div>
  </section>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { speakSmart, speechState, stopSpeaking } from '../utils/speech.js'
import { splitHighlight } from '../utils/highlight.js'
import { PLAYBOOKS } from '../data/playbooks.js'

const props = defineProps({
  /** 语音识别原文 */
  transcript: { type: String, default: '' },
  /** 解析后的结构化摘要对象，未识别时为 null */
  summary: { type: Object, default: null },
  /** 当前场景：回复建议为空时用它取场景现成话术兜底 */
  scene: { type: String, default: 'daily' },
  /** 当前展示的记录 ID；为空时说明还没有可确认的记录，确认条不出现 */
  recordId: { type: Number, default: null },
  /** 已经落库的确认结果：YES / NO / PARTIAL，空串表示未确认 */
  confirmResult: { type: String, default: '' }
})

defineEmits(['adopt', 'confirm'])

/** 三个确认选项：文案短、按钮大，对方一眼就能按 */
const CONFIRM_OPTIONS = [
  { value: 'YES', label: '是' },
  { value: 'NO', label: '否' },
  { value: 'PARTIAL', label: '部分' }
]

const CONFIRM_LABEL = { YES: '是', NO: '否', PARTIAL: '部分' }

/** 确认条下方的一行提示：已确认就复述结论，未确认就说明怎么用 */
const confirmHint = computed(() => {
  const label = CONFIRM_LABEL[props.confirmResult]
  return label ? `已记录：对方选了「${label}」` : '对方看完后点一个，结果会存档到历史记录'
})

/** 正在朗读的回复建议下标；-1 表示没有 */
const speakingIndex = ref(-1)

/** 朗读结束（含被停止）后复位按钮文案 */
watch(
  () => speechState.speaking,
  (isSpeaking) => {
    if (!isSpeaking) speakingIndex.value = -1
  }
)

/** 朗读 / 停止某条回复建议 */
function speakReply (item, index) {
  if (speakingIndex.value === index && speechState.speaking) {
    stopSpeaking()
    return
  }
  speakingIndex.value = index
  speakSmart(item, { voice: 'female', speed: 'normal', source: 'reply' })
}

const todos = computed(() => normalizeList(props.summary && props.summary.todos))
/** F7：把原话里的时间/金额/剂量/日期等关键信息标出来 */
const heroSegs = computed(() => splitHighlight(props.transcript))
/** 人物字段非空才显示卡片：降级摘要里该字段固定为空，不留一张「—」占位卡 */
const hasPerson = computed(() => {
  const p = props.summary && props.summary.person
  return p != null && String(p).trim() !== ''
})
/**
 * 回复建议。
 *
 * 兜底逻辑：老记录（模型可用之前生成的）或空摘要时，摘要里没有回复建议，
 * 这时若界面给一张空卡片，用户就少了一半帮助。
 * 场景剧本里本来就备着现成话术，直接拿来兜底——
 * 与「场景剧本」面板里的内容同源，不会出现两套说法。
 */
const replies = computed(() => {
  const list = normalizeList(props.summary && props.summary.reply_suggestions)
  if (list.length) return list
  const book = PLAYBOOKS[props.scene] || PLAYBOOKS.daily
  return (book && book.phrases ? book.phrases.slice(0, 2) : [])
})

/** 保证是字符串数组，过滤空值 */
function normalizeList (raw) {
  if (!Array.isArray(raw)) return []
  return raw.map((v) => String(v)).filter((v) => v.trim() !== '')
}

/** 空值统一显示为「—」，避免大片留白 */
function value (v) {
  const s = v == null ? '' : String(v).trim()
  return s === '' ? '—' : s
}
</script>

<style scoped lang="scss">
.say {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

/* ============================================================
   F2 确认条
   三个按钮等宽铺满：对方是隔着一张桌子看的，
   按钮不能小到要瞄着点。绿色=是、红色=否、橙色=部分，
   颜色与文字同时表意，色觉障碍用户靠文字也能选。
   ============================================================ */
.confirm {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);

  &__label {
    font-size: 15px;
    font-weight: 600;
    color: var(--c-text-sub);
  }

  &__btns {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 10px;
  }

  &__btn {
    min-height: 52px;
    font-size: 19px;
    font-weight: 700;
    color: var(--c-text);
    background-color: var(--c-surface);
    border: 1.5px solid var(--c-border-strong);
    border-radius: var(--radius-md, 10px);
    cursor: pointer;
    transition: transform 0.12s var(--ease-out), border-color 0.16s, background-color 0.16s;

    &:hover {
      border-color: var(--c-primary);
    }

    &:active {
      transform: scale(0.97);
    }

    /* 已选中的那个按钮高亮：对方按错了能立刻看出来 */
    &[aria-pressed='true'] {
      color: #ffffff;
      border-color: transparent;
    }

    &--yes[aria-pressed='true'] { background-color: var(--c-success); }
    &--no[aria-pressed='true'] { background-color: var(--c-danger); }
    &--partial[aria-pressed='true'] { background-color: var(--c-warn-mark); }
  }

  &__hint {
    font-size: 13px;
    color: var(--c-text-sub);
  }
}

/* 前缀图标：蓝色实心底 + 白色描线，形状即语义 */
.panel-title .step--say {
  svg {
    width: 20px;
    height: 20px;
    fill: none;
    stroke: #ffffff;
    stroke-width: 2;
    stroke-linecap: round;
  }
}

/* ============================================================
   对方原话：全页最核心的内容。
   排成「引文」而不是「卡片」——宋体大字 + 左侧朱砂竖线，
   像报纸上的引文段落：有分量、有留白，不靠框和阴影撑场面。
   ============================================================ */
.hero {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 12px;
  /* 有原文时给足存在感；空态由 &--empty 自己定高度，
     不再让一块「等待说话」的占位区固定吃 200px 的空白。 */
  min-height: 160px;
  padding: 18px 22px 18px 24px;
  background-color: var(--c-primary-soft);
  border: 0;
  border-left: 3px solid var(--c-primary);
  border-radius: var(--radius-lg);
  animation: heroIn 0.42s var(--ease-out) both;

  &__text {
    font-family: var(--font-display);
    font-size: clamp(28px, 2.6vw, 40px);
    font-weight: 600;
    line-height: 1.5;
    letter-spacing: 0.01em;
    color: var(--c-text);
    text-wrap: pretty;
  }

  /* F7 关键信息高亮：时间/金额/剂量/楼层等最怕记错的内容 */
  .hl {
    color: var(--c-text);
    font-weight: 800;
    background-color: #ffe9a8;
    border-radius: 4px;
    padding: 0 3px;
  }

  /* 空态：居中的等待区。
     原来左对齐、字号小，放在 750px 宽的面板里右侧空一大片，
     读起来像「内容还没加载出来」而不是「在等你说话」。
     改成水平居中 + 图标与标题都放大，空态本身成为一块完整的内容。 */
  &--empty {
    align-items: center;
    text-align: center;
    min-height: 0;
    padding: 20px 24px;
    border-left-color: var(--c-border-strong);
  }

  &__icon {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 58px;
    height: 58px;
    color: var(--c-primary);
    background-color: var(--c-primary-soft);
    border: 0;
    border-radius: 50%;

    svg {
      width: 27px;
      height: 27px;
      fill: none;
      stroke: currentColor;
      stroke-width: 1.7;
    }
  }

  &__title {
    font-family: var(--font-display);
    font-size: var(--fs-h3);
    font-weight: 600;
    color: var(--c-text);
  }

  &__hint {
    max-width: 44ch;
    font-size: var(--fs-body);
    line-height: 1.7;
    color: var(--c-text-sub);
    text-wrap: pretty;
  }
}

@keyframes heroIn {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: none; }
}

/* 「要点提炼」小标题：衬线 + 字距，作为二级栏目标题 */
.say__sub {
  margin-bottom: 4px;
  padding-bottom: 8px;
  font-family: var(--font-display);
  font-size: var(--fs-h3);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--c-text);
  border-bottom: 1px solid var(--c-border);
}

.summary__body {
  display: flex;
  flex-direction: column;
  gap: 0;
}

/* ============================================================
   要点条目：编辑式条目行，而不是一堆等大的圆角卡片
   每条用一条发丝线分隔；左侧的彩色竖条全部去掉，
   颜色只留给「核心诉求」一处，避免彩色方块拼贴感
   ============================================================ */
/* 要点卡片容器。
   原来所有卡片纵向堆叠：面板宽 700+ 却整行只放一张卡，
   字数不多的「时间」「地点」也各占一整行 —— 左栏因此被拉得很高，
   页面下方空出一大块，同时右栏显得短。
   改成按宽度自适应两列：短字段并排，长内容跨两列。 */
.grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  border-top: 0;
}

/* 窄屏（手机、平板竖放）回到单列，避免两列把字挤成竖条 */
@media (max-width: 700px) {
  .grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

/* 一句话概述、核心诉求、以及两个列表型卡片跨满整行；
   时间 / 地点 各占一列并排。 */
.grid > .card {
  grid-column: span 1;
}

.grid > .card--lead,
.grid > .card--highlight {
  grid-column: 1 / -1;
}

/* 待办与回复建议在够宽时并排，进一步压掉纵向高度 */
@media (min-width: 701px) {
  .grid > .card--todo,
  .grid > .card--reply {
    grid-column: span 1;
  }
}

.card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 18px 20px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  animation: cardIn 0.42s var(--ease-out) both;
  transition: background-color 0.18s var(--ease-out), border-color 0.18s var(--ease-out);

  /* 悬停时略微提亮边框，提示可读，不改变结构 */
  &:hover {
    background-color: var(--c-surface);
    border-color: var(--c-border-strong);
  }

  &__label {
    display: flex;
    align-items: center;
    gap: 9px;
    font-size: var(--fs-small);
    font-weight: 600;
    letter-spacing: 0.06em;
    color: var(--c-text-sub);
  }

  /* 标题前的小图标：18px 线性，颜色承载字段语义 */
  &__ico {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 18px;
    height: 18px;
    flex: none;
    color: var(--c-text-sub);

    svg {
      display: block;
      width: 100%;
      height: 100%;
    }
  }

  &__tag {
    display: inline-flex;
    align-items: center;
    padding: 1px 9px;
    font-family: var(--font-num);
    font-size: var(--fs-tiny);
    font-weight: 600;
    letter-spacing: 0.08em;
    color: var(--c-primary-dark);
    background-color: var(--c-primary-soft);
    border-radius: var(--radius-pill);

    &--lead {
      color: var(--c-text-sub);
      background-color: var(--c-surface-sunken);
    }
  }

  &__value {
    font-family: var(--font-display);
    font-size: var(--fs-xl);
    font-weight: 600;
    line-height: 1.45;
    letter-spacing: 0.01em;
    color: var(--c-text);
    word-break: break-word;
    text-wrap: pretty;

    &--xl {
      font-size: var(--fs-h2);
      line-height: 1.4;
    }

    &--muted {
      color: var(--c-text-sub);
      font-weight: 400;
      font-family: var(--font-sans);
    }
  }
}

/* 时间 / 地点：次级信息，字号降一档，避免与核心诉求抢焦点 */
.card--time .card__value,
.card--place .card__value {
  font-size: var(--fs-large);
}

/* 核心诉求：唯一需要留意的重点。
   用蓝色浅底 + 蓝色左标双重标记 —— 这是「对方说了什么」里最要紧的一句。 */
.card--highlight {
  padding-left: 18px;
  background-color: var(--c-primary-soft);
  border-color: var(--t-blue-border);
  border-left: 3px solid var(--c-primary);

  .card__label {
    color: var(--c-primary-dark);
  }

  .card__ico {
    color: var(--c-primary);
  }
}

/* 待办 / 回复建议：列表型内容 */
.card--todo,
.card--reply {
  gap: 12px;
}

/* 「我该回什么」用绿色浅底 —— 与上面的蓝色「对方说了什么」形成
   冷暖分工，跟整站的语义映射一致（蓝=听到的，绿=我要说的）。
   这样即使不看标题，用户也能从颜色判断这段话是谁的。 */
.card--reply {
  background-color: var(--c-accent-soft);
  border-color: var(--t-sage-border);

  .card__label {
    color: var(--c-accent-text);
  }

  .card__ico {
    color: var(--c-accent);
  }
}

.list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;

  &__item {
    position: relative;
    padding-left: 20px;
    font-size: var(--fs-body);
    font-weight: 600;
    line-height: 1.6;
    color: var(--c-text);
  }

  /* 用短横线取代大圆点：更克制 */
  &__item::before {
    content: '';
    position: absolute;
    left: 0;
    top: 0.68em;
    width: 11px;
    height: 2px;
    background-color: var(--c-primary);
    border-radius: 1px;
  }

  &--reply &__item::before {
    background-color: var(--c-accent);
  }
}

/* ---------- 回复建议的操作区（朗读 / 采用） ---------- */
.reply-item {
  display: flex;
  flex-direction: column;
  gap: 10px;

  &__acts {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
  }
}

/* 方角描边按钮，不再是药丸 */
.reply-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 40px;
  padding: 0 14px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-signal);
  background-color: transparent;
  border: 1px solid var(--c-signal);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease, transform 0.15s var(--ease-out);

  &:hover {
    color: #ffffff;
    background-color: var(--c-signal-mark);
  }

  &:active {
    transform: translateY(1px);
  }

  &__ico {
    width: 16px;
    height: 16px;
    flex: none;
    fill: currentColor;
  }

  &--adopt {
    color: var(--c-primary-dark);
    border-color: var(--c-primary);

    &:hover {
      color: #ffffff;
      background-color: var(--c-primary-btn);
    }
  }
}

/* 结果卡片淡入：识别完成后结果区更"被看见"，而非生硬地跳出来 */
@keyframes cardIn {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@media (prefers-reduced-motion: reduce) {
  .card {
    animation: none;
  }
}
</style>