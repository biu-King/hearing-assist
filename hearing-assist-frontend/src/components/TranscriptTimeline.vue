<template>
  <div class="tl">
    <div class="tl__bar">
      <p class="tl__lead">
        本次会话的每一轮原话都在这里，按时间排列。
        <span class="tl__lead-sub">带标记的是含金额、时间、地点等关键信息的轮次。</span>
      </p>
      <button
        v-if="records.length > 2"
        class="tl__filter"
        type="button"
        :aria-pressed="onlyKey"
        @click="onlyKey = !onlyKey"
      >
        {{ onlyKey ? '看全部' : '只看关键' }}
      </button>
    </div>

    <ol v-if="visible.length" class="tl__list">
      <li
        v-for="item in visible"
        :key="item.rec.id"
        class="tl__item"
        :class="{ 'tl__item--key': isKey(item.rec.transcript), 'tl__item--active': item.rec.id === activeId }"
      >
        <span class="tl__no" aria-hidden="true">{{ item.no }}</span>
        <div class="tl__body">
          <p class="tl__text"><template v-for="(seg, i) in splitHighlight(item.rec.transcript)" :key="`hl-${i}`"><mark v-if="seg.hit" class="hl">{{ seg.text }}</mark><template v-else>{{ seg.text }}</template></template></p>
          <p class="tl__meta">
            <span v-if="isMock(item.rec)" class="tl__tag tl__tag--mock">示例</span>
            <span v-if="isKey(item.rec.transcript)" class="tl__tag">关键信息</span>
            <!-- F2：这一轮的要点对方是否确认过，回看时一眼可见 -->
            <span
              v-if="item.rec.confirmResult"
              class="tl__tag tl__tag--confirm"
              :class="`tl__tag--${String(item.rec.confirmResult).toLowerCase()}`"
            >{{ confirmLabel(item.rec.confirmResult) }}</span>
            <span v-if="item.gapText" class="tl__gap">间隔 {{ item.gapText }}</span>
            <time v-if="item.rec.createdAt" class="tl__time">{{ formatTime(item.rec.createdAt) }}</time>
          </p>
        </div>
      </li>
    </ol>

    <p v-else-if="records.length" class="tl__none">
      这一轮对话里没有标出关键信息。切换到「看全部」查看完整原话。
    </p>

    <p v-else class="tl__none">
      本次会话还没有记录。开始录音后，每一轮原话都会按时间归档在这里。
    </p>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { gapBetween } from '../utils/time.js'
import { splitHighlight } from '../utils/highlight.js'

const props = defineProps({
  /** 会话内的沟通记录，按时间正序 */
  records: { type: Array, default: () => [] },
  /** 当前选中的记录 ID */
  activeId: { type: [Number, String], default: null }
})

const onlyKey = ref(false)

/**
 * 关键信息判定：听障用户最怕漏掉的就是数字、时间、地点和结论性疑问。
 * 规则命中即标记，不做语义推断，因此不会误标——宁可漏标也不误标。
 */
const KEY_PATTERNS = [
  /\d+(?:\.\d+)?\s*(?:万元|元钱|块钱|元|块|万)/, // 金额
  /\d{1,2}\s*月\s*\d{1,2}\s*[日号]/,                // 日期
  /(?:今天|明天|后天|大后天|周[一二三四五六日天]|礼拜[一二三四五六日天])\s*(?:上午|下午|中午|晚上|早上)?/, // 相对时间
  /\d{1,2}\s*[点时:：]\s*(?:\d{1,2}|半)?/,           // 时刻
  /\d{7,}/,                                        // 电话、证件号等长数字
  /(?:号楼|楼|层|室|窗口|区|栋|单元|路|街|车站|门口)/, // 地点
  /[?？]|吗[?？。！!]?$|多少|哪(里|个|些|儿)|什么时候|怎么|能否|可以吗/ // 疑问与结论性表述
]

/** 该轮是否含关键信息 */
function isKey (text) {
  if (!text) return false
  return KEY_PATTERNS.some((re) => re.test(text))
}

/**
 * 该轮是否为模拟数据。
 *
 * 演示用的记录必须标出来：回放面板是「这次沟通都说了什么」的档案，
 * 混入模拟轮次而不作说明，用户会以为那也是对方说过的话。
 */
function isMock (rec) {
  return !!(rec && rec.summaryJson && rec.summaryJson.includes('_mock'))
}

/** F2 确认结果 → 徽标文案 */
function confirmLabel (result) {
  const map = { YES: '对方确认', NO: '对方否定', PARTIAL: '部分确认' }
  return map[String(result || '').toUpperCase()] || ''
}

/**
 * 可见轮次。
 * 编号取该轮在本次会话中的真实位置，而不是筛选后的序号——
 * 筛掉几轮之后编号出现跳空，正好告诉用户「关键的是第 3、第 7 轮」，
 * 而不是把关键轮次伪装成连续的 1、2、3。
 */
const visible = computed(() => {
  return props.records
    .map((rec, i) => ({
      rec,
      no: i + 1,
      // 相邻两轮的间隔：超过阈值才显示。
      // 听障用户最怕「对方说完了，我不知道是不是在等我回应」——
      // 停顿时长是一个不用模型、仅靠时间戳就能给出的有用信号。
      gapText: gapBetween(rec.createdAt, props.records[i - 1] && props.records[i - 1].createdAt)
    }))
    .filter((item) => !onlyKey.value || isKey(item.rec.transcript))
})

/** 只显示时分，不显示日期——同一次会话里日期是冗余信息 */
function formatTime (value) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const hh = String(date.getHours()).padStart(2, '0')
  const mm = String(date.getMinutes()).padStart(2, '0')
  return `${hh}:${mm}`
}
</script>

<style scoped>
.tl {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.tl__bar {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--c-border);
}

.tl__lead {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.6;
  color: var(--c-text);
}

.tl__lead-sub {
  display: block;
  margin-top: 3px;
  font-size: var(--fs-small);
  color: var(--c-text-sub);
}

.tl__filter {
  flex: 0 0 auto;
  min-height: 32px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.tl__filter:hover {
  color: var(--c-text);
  border-color: var(--c-text-sub);
}

/* 时间轴：左侧一条竖线串起所有轮次 */
.tl__list {
  margin: 0;
  padding: 0;
  list-style: none;
  position: relative;
}

.tl__list::before {
  content: "";
  position: absolute;
  top: 10px;
  bottom: 10px;
  left: 11px;
  width: 1px;
  background-color: var(--c-border);
}

.tl__item {
  position: relative;
  display: flex;
  gap: 13px;
  padding: 9px 0;
}

.tl__no {
  position: relative;
  z-index: 1;
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 23px;
  height: 23px;
  margin-top: 1px;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
  background-color: var(--c-bg);
  border: 1px solid var(--c-border-strong);
  border-radius: 50%;
}

.tl__body {
  flex: 1 1 auto;
  min-width: 0;
  padding-bottom: 2px;
}

.tl__text {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.65;
  color: var(--c-text);
}

/* F7 关键信息高亮 */
.tl__text .hl {
  color: inherit;
  font-weight: 700;
  background-color: #ffe9a8;
  border-radius: 3px;
  padding: 0 2px;
}

/* 关键轮次：序号点转朱砂，正文加左侧朱砂竖条 */
.tl__item--key .tl__no {
  color: #ffffff;
  background-color: var(--c-primary-btn);
  border-color: var(--c-primary-btn);
}

.tl__item--key .tl__text {
  padding-left: 11px;
  border-left: 2px solid var(--c-primary);
}

.tl__item--active .tl__text {
  color: var(--c-text);
  font-weight: 600;
}

.tl__meta {
  display: flex;
  align-items: center;
  gap: 9px;
  margin: 5px 0 0;
}

.tl__tag {
  padding: 1px 6px;
  font-size: var(--fs-tiny);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--c-primary);
  background-color: var(--c-primary-soft);
  border-radius: 2px;
}

.tl__tag--mock {
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
}

/* F2 确认徽标：与历史列表、主区按钮同一套语义色 */
.tl__tag--confirm {
  &.tl__tag--yes {
    color: var(--c-success);
    background-color: var(--c-signal-soft);
  }

  &.tl__tag--no {
    color: var(--c-danger);
    background-color: var(--c-danger-soft);
  }

  &.tl__tag--partial {
    color: var(--c-warn);
    background-color: var(--c-warn-soft);
  }
}

.tl__time {
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
}

/* 停顿间隔：冷灰底小字，不抢「关键信息」的朱砂视觉 */
.tl__gap {
  padding: 1px 6px;
  font-size: var(--fs-tiny);
  font-family: var(--font-num);
  color: var(--t-sage-strong);
  background-color: var(--t-sage-bg);
  border-radius: 2px;
}

.tl__none {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.7;
  color: var(--c-text-sub);
}
</style>
