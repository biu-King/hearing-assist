<template>
  <div class="chk">
    <!-- 总体进度：一眼看到这次沟通还剩多少没确认 -->
    <div class="chk__top">
      <p class="chk__count">
        <span class="chk__done">{{ doneCount }}</span>
        <span class="chk__sep">/</span>
        <span class="chk__total">{{ totalCount }}</span>
        <span class="chk__unit">项已确认</span>
      </p>
      <button
        v-if="doneCount > 0"
        class="chk__reset"
        type="button"
        @click="clear"
      >
        全部重置
      </button>
    </div>

    <!-- 清单模板：把上次没问清楚的项存下来，下次带回来提醒 -->
    <div class="tpl">
      <p v-if="templateUnansweredCount > 0" class="tpl__hint">
        上次（{{ templateSavedAt }}）有 {{ templateUnansweredCount }} 项没问清楚
        <button class="tpl__btn" type="button" @click="carryOver">带入这次</button>
      </p>
      <p v-else class="tpl__hint tpl__hint--empty">还没有存过清单模板</p>
      <div class="tpl__acts">
        <button class="tpl__btn tpl__btn--main" type="button" @click="saveSceneTemplate">存为我的清单</button>
        <button v-if="templateSavedAt" class="tpl__btn" type="button" @click="resetTemplate">清除</button>
      </div>
    </div>

    <!-- 场景必问项：与「场景剧本」共享同一份勾选状态 -->
    <section v-if="questions.length" class="grp">
      <h3 class="grp__label">
        {{ playbook.label }}场景必问
        <span class="grp__count">{{ sceneDoneCount }}/{{ questions.length }}</span>
      </h3>
      <ul class="grp__list">
        <li v-for="item in rankedQuestions" :key="`q-${item.index}`" class="row">
          <button
            class="row__check"
            type="button"
            role="checkbox"
            :aria-checked="isDone(itemKey(item.index))"
            :aria-label="`标记已问：${item.q}`"
            @click="toggle(itemKey(item.index))"
          >
            <svg v-if="isDone(itemKey(item.index))" viewBox="0 0 24 24" aria-hidden="true">
              <path d="M5.5 12.4 10 16.8 18.5 7.6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
          <span class="row__text" :class="{ 'row__text--done': isDone(itemKey(item.index)) }">{{ item.q }}</span>
          <span
            v-if="item.boosted"
            class="row__hot"
            :title="`你最近的沟通里多次出现：${topicLabels(item.topics)}`"
          >常问</span>
        </li>
      </ul>
    </section>

    <!-- 摘要待办：来自本次识别结果的真实待办 -->
    <section v-if="todos.length" class="grp">
      <h3 class="grp__label">
        本次沟通的待办
        <span class="grp__count">{{ todoDoneCount }}/{{ todos.length }}</span>
      </h3>
      <ul class="grp__list">
        <li v-for="(t, i) in todos" :key="`t-${i}`" class="row">
          <button
            class="row__check"
            type="button"
            role="checkbox"
            :aria-checked="isDone(todoKey(t, i))"
            :aria-label="`标记完成：${t}`"
            @click="toggle(todoKey(t, i))"
          >
            <svg v-if="isDone(todoKey(t, i))" viewBox="0 0 24 24" aria-hidden="true">
              <path d="M5.5 12.4 10 16.8 18.5 7.6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
          <span class="row__text" :class="{ 'row__text--done': isDone(todoKey(t, i)) }">{{ t }}</span>
        </li>
      </ul>
    </section>

    <!-- 教练指出的待落实事项 -->
    <section v-if="missed.length" class="grp">
      <h3 class="grp__label">
        还没落实的事
        <span class="grp__count">{{ missedDoneCount }}/{{ missed.length }}</span>
      </h3>
      <ul class="grp__list">
        <li v-for="(m, i) in missed" :key="`m-${i}`" class="row row--missed">
          <button
            class="row__check"
            type="button"
            role="checkbox"
            :aria-checked="isDone(missedKey(m, i))"
            :aria-label="`标记落实：${m}`"
            @click="toggle(missedKey(m, i))"
          >
            <svg v-if="isDone(missedKey(m, i))" viewBox="0 0 24 24" aria-hidden="true">
              <path d="M5.5 12.4 10 16.8 18.5 7.6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
          <span class="row__text" :class="{ 'row__text--done': isDone(missedKey(m, i)) }">{{ m }}</span>
        </li>
      </ul>
    </section>

    <!-- 上次没问清楚的项：模板里带过来，提醒这次别再漏 -->
    <section v-if="carried.length" class="grp">
      <h3 class="grp__label">
        上次没问清楚的
        <span class="grp__count">{{ carriedDoneCount }}/{{ carried.length }}</span>
      </h3>
      <ul class="grp__list">
        <li v-for="(t, i) in carried" :key="`c-${i}`" class="row">
          <button
            class="row__check"
            type="button"
            role="checkbox"
            :aria-checked="isDone(carryKey(t, i))"
            :aria-label="`标记已问：${t}`"
            @click="toggle(carryKey(t, i))"
          >
            <svg v-if="isDone(carryKey(t, i))" viewBox="0 0 24 24" aria-hidden="true">
              <path d="M5.5 12.4 10 16.8 18.5 7.6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
          <span class="row__text" :class="{ 'row__text--done': isDone(carryKey(t, i)) }">{{ t }}</span>
        </li>
      </ul>
    </section>

    <!-- 我自己加的问题：每个用户要问的东西不一样，这一栏就是留给他的 -->
    <section class="grp">
      <h3 class="grp__label">
        我自己加的问题
        <span class="grp__count">{{ customDoneCount }}/{{ customQuestions.length }}</span>
      </h3>
      <form class="add" @submit.prevent="addCustom">
        <input
          v-model="draftCustom"
          class="add__input"
          type="text"
          placeholder="写下你要问的问题，比如「医保能报多少」"
          aria-label="添加自己的问题"
        />
        <button class="add__btn" type="submit" :disabled="!draftCustom.trim()">加入</button>
      </form>
      <ul v-if="customQuestions.length" class="grp__list">
        <li v-for="(c, i) in customQuestions" :key="`u-${i}`" class="row">
          <button
            class="row__check"
            type="button"
            role="checkbox"
            :aria-checked="isDone(customKey(c, i))"
            :aria-label="`标记已问：${c}`"
            @click="toggle(customKey(c, i))"
          >
            <svg v-if="isDone(customKey(c, i))" viewBox="0 0 24 24" aria-hidden="true">
              <path d="M5.5 12.4 10 16.8 18.5 7.6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
          <span class="row__text" :class="{ 'row__text--done': isDone(customKey(c, i)) }">{{ c }}</span>
          <button class="row__del" type="button" :aria-label="`删除问题：${c}`" @click="removeCustom(i)">删除</button>
        </li>
      </ul>
      <p v-else class="grp__empty">还没有自己的问题。加进来的问题会按场景记住，下次自动带出。</p>
    </section>

    <p v-if="totalCount === 0" class="chk__none">
      还没有可核对的事项。录一轮对话或切换到场景剧本，这里会自动生成清单。
    </p>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { getPlaybook } from '../data/playbooks.js'
import { useChecklist } from '../composables/useChecklist.js'
import { rankQuestions, topicLabels } from '../utils/relevance.js'
import { loadTemplate, saveTemplate, clearTemplate, formatSavedAt } from '../utils/template.js'
import { toastError, toastInfo, toastSuccess } from '../composables/useToast.js'

const props = defineProps({
  /** 当前沟通场景 */
  scene: { type: String, default: 'daily' },
  /** 本次识别摘要，从中取待办 */
  summary: { type: Object, default: null },
  /** 教练指出的待落实事项 */
  missed: { type: Array, default: () => [] },
  /** 该场景的历史文本，用于把常问项提前 */
  historyText: { type: String, default: '' }
})

const { isDone, toggle, clear } = useChecklist()

const playbook = computed(() => getPlaybook(props.scene))
const questions = computed(() => playbook.value.questions)

/** 必问项按「你最近反复问到的类型」排序；保留原下标以对齐勾选状态 */
const rankedQuestions = computed(() => rankQuestions(playbook.value.questions, props.historyText))

const todos = computed(() => {
  const list = props.summary && props.summary.todos
  if (!Array.isArray(list)) return []
  return list.filter((x) => typeof x === 'string' && x.trim()).map((x) => x.trim())
})

function itemKey (index) { return `${props.scene}:${index}` }
function todoKey (text, index) { return `todo:${props.scene}:${index}:${text}` }
function missedKey (text, index) { return `missed:${props.scene}:${index}:${text}` }
function carryKey (text, index) { return `carry:${props.scene}:${index}:${text}` }
function customKey (text, index) { return `custom:${props.scene}:${index}:${text}` }

const sceneDoneCount = computed(() => questions.value.filter((_, i) => isDone(itemKey(i))).length)
const todoDoneCount = computed(() => todos.value.filter((t, i) => isDone(todoKey(t, i))).length)
const missedDoneCount = computed(() => props.missed.filter((m, i) => isDone(missedKey(m, i))).length)

// ===== 本地模板：上次没问清楚的项 + 我自己加的问题 =====

/** 从模板带进来的「上次没问清楚的」条目 */
const carried = ref([])
/** 我自己添加的问题 */
const customQuestions = ref([])
/** 模板保存时间的中文短格式 */
const templateSavedAt = ref('')
/** 模板里存了多少条未问项（用于提示文案） */
const templateUnansweredCount = ref(0)
/** 新问题的输入框内容 */
const draftCustom = ref('')

/** 读取本场景已保存的模板 */
function loadSceneTemplate () {
  const tpl = loadTemplate(props.scene)
  if (!tpl) {
    carried.value = []
    customQuestions.value = []
    templateSavedAt.value = ''
    templateUnansweredCount.value = 0
    return
  }
  templateSavedAt.value = formatSavedAt(tpl.savedAt)
  templateUnansweredCount.value = tpl.unanswered.length
  customQuestions.value = tpl.custom.slice()
  // 「上次没问清楚的」只带入还没确认过的，已确认的留在历史里不重复提醒
  carried.value = tpl.unanswered.filter((t, i) => !isDone(carryKey(t, i)))
}

/** 把模板里的未问项带入本次清单 */
function carryOver () {
  const tpl = loadTemplate(props.scene)
  if (!tpl) return
  const fresh = tpl.unanswered.filter((t, i) => !isDone(carryKey(t, i)) && !carried.value.includes(t))
  carried.value = carried.value.concat(fresh)
}

/** 添加一条自己的问题 */
function addCustom () {
  const text = draftCustom.value.trim()
  if (!text) return
  if (!customQuestions.value.includes(text)) customQuestions.value = customQuestions.value.concat(text)
  draftCustom.value = ''
}

/** 删除一条自己的问题 */
function removeCustom (index) {
  customQuestions.value = customQuestions.value.filter((_, i) => i !== index)
}

/**
 * 把当前场景的「没问清楚的项」与「我自己的问题」存成模板。
 * 存的是未确认项——下次带回来提醒，而不是替用户宣称已经问过。
 */
function saveSceneTemplate () {
  const unanswered = questions.value.filter((q, i) => !isDone(itemKey(i)))
  const ok = saveTemplate(props.scene, { unanswered, custom: customQuestions.value })
  if (ok) {
    templateSavedAt.value = formatSavedAt(new Date().toISOString())
    templateUnansweredCount.value = unanswered.length
    toastSuccess('已存为清单模板，下次可直接带入')
  } else {
    toastError('保存失败：浏览器存储空间可能已满')
  }
}

/** 清除本场景模板 */
function resetTemplate () {
  clearTemplate(props.scene)
  carried.value = []
  customQuestions.value = []
  templateSavedAt.value = ''
  templateUnansweredCount.value = 0
  toastInfo('清单模板已清除')
}

const carriedDoneCount = computed(() => carried.value.filter((t, i) => isDone(carryKey(t, i))).length)
const customDoneCount = computed(() => customQuestions.value.filter((c, i) => isDone(customKey(c, i))).length)

const totalCount = computed(
  () => questions.value.length + todos.value.length + props.missed.length
    + carried.value.length + customQuestions.value.length
)
const doneCount = computed(
  () => sceneDoneCount.value + todoDoneCount.value + missedDoneCount.value
    + carriedDoneCount.value + customDoneCount.value
)

// 场景切换时重新读模板：不同场景的清单互不串台
watch(() => props.scene, () => loadSceneTemplate(), { immediate: true })
</script>

<style scoped>
.chk {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.chk__top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--c-border);
}

.chk__count {
  margin: 0;
  font-family: var(--font-num);
  font-size: var(--fs-body);
  color: var(--c-text-sub);
}

.chk__done {
  font-size: var(--fs-h3);
  font-weight: 700;
  color: var(--c-primary);
}

.chk__sep { margin: 0 3px; color: var(--c-text-sub); }
.chk__total { font-size: var(--fs-h3); font-weight: 700; color: var(--c-text); }

.chk__unit {
  margin-left: 8px;
  font-family: var(--font-sans);
  font-size: var(--fs-small);
  color: var(--c-text-sub);
}

.chk__reset {
  min-height: 30px;
  padding: 0 10px;
  font-family: inherit;
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.chk__reset:hover {
  color: var(--c-text);
  border-color: var(--c-text-sub);
}

/* 清单模板区：与进度条之间用一条淡线分隔，不喧宾夺主 */
.tpl {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--c-border);
}

.tpl__hint {
  margin: 0;
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
}

.tpl__hint--empty { color: var(--c-border-strong); }

.tpl__acts {
  display: flex;
  gap: 8px;
}

.tpl__btn {
  margin-left: 8px;
  /* 桌面端也守住 34px 命中高度（scoped 特异性高于全局补丁，必须在此生效） */
  min-height: 34px;
  padding: 0 10px;
  font-family: inherit;
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.tpl__btn:hover {
  color: var(--c-text);
  border-color: var(--c-text-sub);
}

.tpl__btn--main {
  margin-left: 0;
  color: var(--c-primary);
  border-color: var(--c-primary);
}

.tpl__btn--main:hover {
  color: var(--c-primary-dark);
  border-color: var(--c-primary-dark);
}

/* 我自己加的问题：输入框 + 加入按钮 */
.add {
  display: flex;
  gap: 8px;
  margin-bottom: 4px;
}

.add__input {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 34px;
  padding: 0 10px;
  font-family: inherit;
  font-size: var(--fs-small);
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
}

.add__input:focus {
  outline: none;
  border-color: var(--c-primary);
}

.add__btn {
  flex: 0 0 auto;
  min-height: 34px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  color: var(--c-primary);
  background-color: transparent;
  border: 1px solid var(--c-primary);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.add__btn:disabled {
  color: var(--c-border-strong);
  border-color: var(--c-border);
  cursor: not-allowed;
}

.grp__empty {
  margin: 0;
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
}

/* 删除自定义问题 */
.row__del {
  flex: 0 0 auto;
  margin-left: auto;
  padding: 0 6px;
  font-family: inherit;
  font-size: var(--fs-tiny);
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  cursor: pointer;
}

.row__del:hover { color: var(--c-danger); }

/* 常问标注 */
.row__hot {
  flex: 0 0 auto;
  align-self: flex-start;
  padding: 1px 6px;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: #ffffff;
  background-color: var(--c-quartary);
  border: 0;
  border-radius: var(--radius-pill);
  cursor: help;
}

.grp {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 14px 16px;
  background-color: var(--c-quartary-soft);
  border: 1px solid var(--t-apricot-border);
  border-radius: var(--radius);
}

.grp__label {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin: 0;
  padding-bottom: 6px;
  border-bottom: 1px solid #ffd9a0;
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--c-quartary-text);
}

.grp__count {
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  font-weight: 400;
  color: var(--c-text-sub);
}

.grp__list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px solid var(--c-border);
}

.row:last-child { border-bottom: 0; }

.row--missed .row__text { color: var(--c-text); }

.row__check {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  margin-top: 2px;
  padding: 0;
  color: #ffffff;
  background-color: transparent;
  border: 1.5px solid var(--c-border-strong);
  border-radius: var(--radius-xs);
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.row__check:hover { border-color: var(--c-primary); }

.row__check[aria-checked='true'] {
  background-color: var(--c-primary-btn);
  border-color: var(--c-primary-btn);
}

.row__check svg { width: 13px; height: 13px; }

/* 复选框热区扩到 40×40（手机+平板触控区间 ≤1024px）：视觉框仍为 18px，居中绘制在透明大按钮上。
   基线审计：原按钮仅 18×18，位于清单每一行最左，单手点选极易误触相邻行。 */
@media (max-width: 1024px) {
  .row__check {
    position: relative;
    width: 40px;
    height: 40px;
    margin-top: -7px; /* 抵消按钮加高带来的首行下沉，保持视觉框与文字对齐 */
    border: 0;
    background-color: transparent;
  }

  .row__check::before {
    content: '';
    position: absolute;
    left: 50%;
    top: 50%;
    width: 18px;
    height: 18px;
    transform: translate(-50%, -50%);
    background-color: transparent;
    border: 1.5px solid var(--c-border-strong);
    border-radius: var(--radius-xs);
  }

  .row__check[aria-checked='true'] {
    border-color: transparent;
    background-color: transparent;
  }

  .row__check[aria-checked='true']::before {
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-btn);
  }

  .row__check svg {
    position: relative;
    z-index: 1;
  }

  .tpl__btn {
    min-height: 40px;
  }
}

/* 手机端清单行间距更紧凑 */
@media (max-width: 767px) {
  .row {
    gap: 6px;
  }
}

.row__text {
  font-size: var(--fs-body);
  line-height: 1.6;
  color: var(--c-text);
  transition: color 0.15s ease;
}

.row__text--done {
  color: var(--c-text-sub);
  text-decoration: line-through;
  text-decoration-color: var(--c-border-strong);
}

.chk__none {
  margin: 0;
  font-size: var(--fs-body);
  line-height: 1.7;
  color: var(--c-text-sub);
}
</style>
