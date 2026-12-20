<template>
  <section class="history" aria-labelledby="history-title">
    <!-- 历史记录已移入顶栏抽屉，不再属于主工作台的栏目序列，因此不再编号 -->
    <h2 id="history-title" class="panel-title panel-title--history">
      历史记录
    </h2>

    <!-- 关键词搜索（板块三 · 搜索记录） -->
    <form class="history__search" @submit.prevent="submitSearch">
      <label class="sr-only" for="history-search">按关键词搜索历史记录</label>
      <div class="searchbox">
        <span class="searchbox__icon" aria-hidden="true">
          <svg viewBox="0 0 24 24">
            <circle cx="11" cy="11" r="6.2" fill="none" stroke="currentColor" stroke-width="1.8" />
            <path d="M15.6 15.6 20 20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
          </svg>
        </span>
        <input
          id="history-search"
          v-model.trim="keyword"
          class="searchbox__input"
          type="search"
          placeholder="搜索关键词，如：医院、168"
          :disabled="loading"
        />
        <button
          v-if="keyword"
          class="searchbox__clear"
          type="button"
          aria-label="清除关键词"
          :disabled="loading"
          @click="clearSearch"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M7 7l10 10M17 7L7 17" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
          </svg>
        </button>
      </div>
      <button class="btn btn--small" type="submit" :disabled="loading">搜索</button>
    </form>

    <div class="history__bar">
      <span class="history__count">共 <strong>{{ items.length }}</strong> 条</span>
      <div class="history__tools">
        <button
          class="btn btn--ghost btn--small"
          type="button"
          :disabled="!items.length"
          @click="exportRecords"
        >
          <svg class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M12 4v10" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
            <path d="M8 10.5 12 14.5 16 10.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
            <path d="M5 18.5h14" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
          </svg>
          导出文本
        </button>
        <button class="btn btn--ghost btn--small" :disabled="loading" @click="$emit('refresh')">
          <svg class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M20 11.5A8 8 0 1 1 17.4 6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
            <path d="M20 3.5v4.2h-4.2" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          {{ loading ? '刷新中…' : '刷新' }}
        </button>
      </div>
    </div>

    <!-- 骨架屏：加载时用与真实条目同形的灰块占位。
         只写「正在加载…」时，列表区域会先塌成一行字再突然长出来，
         页面跳一下；骨架屏保持高度稳定，观感上「内容正在填进来」。 -->
    <ul v-if="loading && !items.length" class="history__list" aria-hidden="true">
      <li v-for="n in 4" :key="`sk-${n}`" class="record-row">
        <div class="record record--skeleton">
          <span class="skeleton skeleton--time" />
          <span class="skeleton skeleton--line" />
          <span class="skeleton skeleton--line skeleton--short" />
        </div>
      </li>
    </ul>

    <p v-else-if="!items.length" class="history__empty">
      {{ keyword ? '没有匹配的记录，换个关键词试试。' : '暂无历史记录，录制一次后会出现在这里。' }}
    </p>

    <ul v-else class="history__list">
      <li v-for="item in items" :key="item.id" class="record-row">
        <button
          class="record"
          :class="{ 'record--active': item.id === activeId }"
          :aria-current="item.id === activeId ? 'true' : undefined"
          @click="$emit('select', item)"
        >
          <span class="record__head">
            <span class="record__time">{{ formatTime(item.createdAt) }}</span>
            <span v-if="isMockItem(item)" class="record__flag record__flag--mock">示例</span>
            <span v-if="hasSummary(item)" class="record__flag">要点</span>
            <!-- F2：对方当面确认过的记录给一个徽标，扫一眼就知道哪次「问清楚了」 -->
            <span
              v-if="item.confirmResult"
              class="record__flag record__flag--confirm"
              :class="`record__flag--${String(item.confirmResult).toLowerCase()}`"
            >{{ confirmLabel(item.confirmResult) }}</span>
          </span>
          <span class="record__text">{{ preview(item) }}</span>
        </button>
        <button
          class="record__del"
          type="button"
          :aria-label="'删除 ' + formatTime(item.createdAt) + ' 的记录'"
          @click="$emit('delete', item)"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M7 7l10 10M17 7L7 17" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
          </svg>
        </button>
      </li>
    </ul>
  </section>
</template>

<script setup>
import { ref } from 'vue'
import { useChecklist } from '../composables/useChecklist.js'
import { PLAYBOOKS, PLAYBOOK_ORDER } from '../data/playbooks.js'
import { buildExportText, isMockItem, parseSummary } from '../utils/exportDoc.js'
import { toastSuccess } from '../composables/useToast.js'

/** 与「核对清单」面板共享同一份勾选状态 */
const { isDone } = useChecklist()

const props = defineProps({
  items: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  activeId: { type: Number, default: null },
  /**
   * 沟通教练建议对象，用于导出档案。
   * 结构 {clarify:[], missed:[], strategy:[], risk:[]}；
   * 传 null 表示本次没有可导出的建议，导出文件里就不写这一段。
   */
  coach: { type: Object, default: null }
})

const emit = defineEmits(['select', 'refresh', 'search', 'delete'])

/** 搜索关键词（本地维护，提交时上抛给父组件去请求） */
const keyword = ref('')

function submitSearch () {
  emit('search', keyword.value)
}

function clearSearch () {
  keyword.value = ''
  emit('search', '')
}

/** 该条是否已生成结构化摘要（用于显示「要点」标记） */
function hasSummary (item) {
  const parsed = parseSummary(item.summaryJson)
  return !!(parsed && (parsed.summary || parsed.key_request))
}

/** F2 确认结果 → 徽标文案；未知值返回空串，徽标就不显示 */
function confirmLabel (result) {
  const map = { YES: '对方确认', NO: '对方否定', PARTIAL: '部分确认' }
  return map[String(result || '').toUpperCase()] || ''
}

/** 取摘要里的概述作为列表摘要，没有则退回原文 */
function preview (item) {
  const parsed = parseSummary(item.summaryJson)
  const text = (parsed && parsed.summary) || item.transcript || ''
  return text.length > 40 ? `${text.slice(0, 40)}…` : text || '（无内容）'
}


/** 2026-10-08T09:39:35 → 10-08 09:39 */
function formatTime (raw) {
  if (!raw) return '--'
  const m = String(raw).match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/)
  if (!m) return String(raw)
  return `${m[2]}-${m[3]} ${m[4]}:${m[5]}`
}

/** 完整时间，导出文件里需要年份 */
function formatFull (raw) {
  if (!raw) return '—'
  const m = String(raw).match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/)
  if (!m) return String(raw)
  return `${m[1]}-${m[2]}-${m[3]} ${m[4]}:${m[5]}`
}

/** 时间戳文件名：沟通记录_20261015_1602.txt */
function exportFileName () {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `沟通记录_${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}_${p(d.getHours())}${p(d.getMinutes())}.txt`
}

/**
 * 生成场景必问清单的导出文字。
 *
 * 与界面上的「核对清单」同源：读取同一个勾选状态（useChecklist 单例），
 * 所以导出文件里标「已确认」的项，和用户在界面上看到的完全一致。
 * 清单条目的 key 规则与 ChecklistPanel 保持一致（场景:序号）。
 */
function buildChecklistLines () {
  const lines = []
  PLAYBOOK_ORDER.forEach((scene) => {
    const book = PLAYBOOKS[scene]
    if (!book || !book.questions || !book.questions.length) return
    lines.push(`${book.label}：`)
    book.questions.forEach((q, i) => {
      const mark = isDone(`${scene}:${i}`) ? '[已确认]' : '[未确认]'
      lines.push(`  ${mark} ${q}`)
    })
    lines.push('')
  })
  return lines
}

/**
 * 把当前列表导出为纯文本，便于发给家人或医生。
 * 导出的是「当前筛选结果」，与界面所见一致。
 *
 * 档案由四部分组成，对应系统的四个板块：
 *   ① 沟通记录（原文 + 逐轮要点）
 *   ② 沟通教练建议（该追问什么、还没落实什么、哪些数字要再核）
 *   ③ 场景必问清单（标注哪些已确认）
 *   ④ 说明与免责
 * 就医、办事场景里，用户常需要把「问了什么、确认了什么」出示给第三方，
 * 只导出原文是不够的。
 */
function exportRecords () {
  if (!props.items.length) return

  // 文本构建交给纯函数模块：导出是唯一「离开系统给别人看」的产物，
  // 示例数据的标注口径必须能被断言锁住，不能埋在组件里靠人盯。
  const text = buildExportText({
    items: props.items,
    exportedAt: formatFull(new Date().toISOString()),
    keyword: keyword.value,
    formatFull,
    coach: props.coach,
    checklistLines: buildChecklistLines()
  })

  const blob = new Blob([`\uFEFF${text}`], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = exportFileName()
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
  // 导出是「离开系统」的动作，必须明确告诉用户文件已经生成
  const n = props.items.length
  toastSuccess(`已导出 ${n} 条记录的沟通档案`)
}
</script>

<style scoped lang="scss">
.history {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.history__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.history__tools {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

/* 搜索行用 grid 锁定为「输入框占满 + 按钮固定宽」，避免 flex-wrap 把按钮挤到下一行 */
.history__search {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
  align-items: stretch;
}

/* ---------- 搜索框（带图标与清除按钮） ---------- */
.searchbox {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  min-height: 48px;
  padding: 0 14px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-sm);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;

  &:focus-within {
    border-color: var(--c-primary);
    box-shadow: var(--ring);
  }

  &__icon {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 20px;
    height: 20px;
    flex: none;
    color: var(--c-text-sub);

    svg {
      display: block;
      width: 100%;
      height: 100%;
    }
  }

  &__input {
    flex: 1 1 auto;
    min-width: 0;
    padding: 10px 0;
    font-family: inherit;
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--c-text);
    text-overflow: ellipsis;
    background: transparent;
    border: 0;
    outline: none;
  }

  &__input::placeholder {
    font-weight: 400;
    color: #918a80;
    text-overflow: ellipsis;
  }

  &__clear {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 34px;
    height: 34px;
    flex: none;
    color: var(--c-text-sub);
    background-color: var(--c-surface-sunken);
    border: 0;
    border-radius: 50%;
    cursor: pointer;

    svg {
      width: 16px;
      height: 16px;
    }
  }

  &__clear:hover {
    color: var(--c-danger-dark);
    background-color: var(--c-danger-soft);
  }
}

/* 小按钮内的图标 */
.btn-ico {
  width: 18px;
  height: 18px;
  flex: none;
}

.history__count {
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-text-sub);

  strong {
    font-family: var(--font-num);
    font-size: var(--fs-large);
    font-weight: 600;
    color: var(--c-primary-dark);
  }
}

.history__empty {
  padding: 34px 20px;
  font-size: var(--fs-body);
  color: var(--c-text-sub);
  text-align: center;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
}

.history__list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin: 0;
  padding: 2px;
  list-style: none;
}

/* 单列（窄屏）时给列表一个上限，避免页面被一长串记录拉得过长 */
@media (max-width: 1280px) {
  .history__list {
    max-height: 70vh;
    overflow-y: auto;
  }
}

.record {
  display: flex;
  flex-direction: column;
  gap: 7px;
  width: 100%;
  padding: 14px 12px;
  text-align: left;
  /* 历史条目用浅灰底，与当前会话的白色卡片区分开——
     历史是「过去的事」，当前是「正在发生的事」。 */
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  cursor: pointer;
  transition: border-color 0.15s var(--ease), background-color 0.15s var(--ease),
    transform 0.15s var(--ease-out);

  &:hover {
    background-color: rgba(255, 253, 249, 0.75);
    transform: translateX(3px);
  }

  /* 选中态：左侧靛青竖条，不再整块染色 */
  /* 选中中的那条：蓝色浅底 + 左侧蓝条，与未选中的灰底明显不同 */
  &--active {
    background-color: var(--c-primary-soft);
    border-color: var(--t-blue-border);
    box-shadow: inset 3px 0 0 var(--c-primary);
  }

  &__head {
    display: flex;
    align-items: center;
    gap: 10px;
    flex-wrap: nowrap;
  }

  &__time {
    flex: none;
    font-family: var(--font-num);
    font-size: var(--fs-tiny);
    font-weight: 600;
    letter-spacing: 0.04em;
    white-space: nowrap;
    color: var(--c-text-sub);
  }

  /* 徽章不参与收缩，避免被挤成竖排的「要 / 点」 */
  &__flag {
    flex: none;
    padding: 1px 8px;
    font-size: var(--fs-tiny);
    font-weight: 600;
    line-height: 1.5;
    white-space: nowrap;
    color: var(--c-signal);
    background-color: var(--c-signal-soft);
    border: 0;
    border-radius: 2px;
  }

  /* 示例数据用中性色，和「要点」区分开：一个是状态，一个是性质 */
  &__flag--mock {
    color: var(--c-text-sub);
    background-color: transparent;
    border: 1px solid var(--c-border-strong);
  }

  /* F2 确认徽标：是=绿、否=红、部分=橙，与主区确认按钮同一套语义色 */
  &__flag--confirm {
    &.record__flag--yes {
      color: var(--c-success);
      background-color: var(--c-signal-soft);
    }

    &.record__flag--no {
      color: var(--c-danger);
      background-color: var(--c-danger-soft);
    }

    &.record__flag--partial {
      color: var(--c-warn);
      background-color: var(--c-warn-soft);
    }
  }

  &__text {
    font-size: var(--fs-body);
    font-weight: 600;
    color: var(--c-text);
    line-height: 1.4;
  }
}

.record--skeleton {
  gap: 10px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  cursor: default;
}

.skeleton--time {
  width: 84px;
  height: 13px;
}

.skeleton--line {
  width: 100%;
  height: 17px;
}

.skeleton--short {
  width: 62%;
}

.record-row {
  display: flex;
  align-items: stretch;
  gap: 10px;
  animation: rowIn 0.34s var(--ease-out) both;

  .record {
    flex: 1 1 auto;
    width: auto;
  }
}

/* 列表逐条淡入，避免整屏记录一次性硬弹出 */
.record-row:nth-child(1) { animation-delay: 0.02s; }
.record-row:nth-child(2) { animation-delay: 0.06s; }
.record-row:nth-child(3) { animation-delay: 0.1s; }
.record-row:nth-child(4) { animation-delay: 0.14s; }
.record-row:nth-child(5) { animation-delay: 0.18s; }
.record-row:nth-child(n + 6) { animation-delay: 0.22s; }

@keyframes rowIn {
  from {
    opacity: 0;
    transform: translateX(8px);
  }
  to {
    opacity: 1;
    transform: translateX(0);
  }
}

@media (prefers-reduced-motion: reduce) {
  .record-row {
    animation: none;
  }
}

/* 删除按钮：默认隐藏，鼠标悬停或键盘聚焦到该条时才淡入（避免每行都挂一个突兀的 X） */
.record__del {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  align-self: center;
  flex: 0 0 auto;
  width: 36px;
  height: 36px;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  border-radius: 50%;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.16s ease, color 0.16s ease, background-color 0.16s ease;

  svg {
    width: 18px;
    height: 18px;
    fill: none;
    stroke: currentColor;
    stroke-width: 2;
    stroke-linecap: round;
  }

  &:hover {
    color: var(--c-danger-dark);
    background-color: var(--c-danger-soft);
  }

  &:focus-visible {
    opacity: 1;
  }
}

.record-row:hover .record__del,
.record-row:focus-within .record__del {
  opacity: 1;
}
</style>