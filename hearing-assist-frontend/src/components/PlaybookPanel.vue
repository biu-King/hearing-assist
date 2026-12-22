<template>
  <div class="play">
    <!-- 这一场景到底要办成什么事：先说清楚目标，再列问题 -->
    <p class="play__intent">{{ playbook.intent }}</p>

    <section class="play__block play__block--list">
      <h3 class="play__label">
        必问清单
        <span class="play__count">{{ confirmedCount }}/{{ playbook.questions.length }}</span>
      </h3>
      <ul class="play__list">
        <li v-for="item in rankedQuestions" :key="item.q" class="play__item">
          <button
            class="play__check"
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
          <span class="play__text" :class="{ 'play__text--done': isDone(itemKey(item.index)) }">{{ item.q }}</span>
          <!-- 常问标注：只说明「你最近反复问到这类」，不解释成系统判断 -->
          <span
            v-if="item.boosted"
            class="play__hot"
            :title="`你最近的沟通里多次出现：${topicLabels(item.topics)}`"
          >常问</span>
        </li>
      </ul>
    </section>

    <section class="play__block play__block--phrase">
      <h3 class="play__label">现成话术</h3>
      <p class="play__note">照着念即可，不用临场组织语言。</p>
      <ul class="play__phrases">
        <li v-for="(p, i) in playbook.phrases" :key="p" class="phrase">
          <p class="phrase__text">{{ p }}</p>
          <div class="phrase__acts">
            <button class="phrase__btn" type="button" @click="speak(p, i)">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M4.5 9.4h3.1L11.2 6.2v11.6L7.6 14.6H4.5z" fill="currentColor" />
                <path d="M15 9.6a3.6 3.6 0 0 1 0 4.8" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              </svg>
              {{ speakingIndex === i ? '停止' : '朗读' }}
            </button>
            <button class="phrase__btn phrase__btn--adopt" type="button" @click="$emit('adopt', p)">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M10 6.5v9a3 3 0 0 0 3 3h5.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
                <path d="M13.5 8.5 10.5 6.5 13.5 4.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
              说这句
            </button>
          </div>
        </li>
      </ul>
    </section>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { getPlaybook } from '../data/playbooks.js'
import { useChecklist } from '../composables/useChecklist.js'
import { speakSmart, speechState, stopSpeaking } from '../utils/speech.js'
import { rankQuestions, topicLabels } from '../utils/relevance.js'

const props = defineProps({
  /** 当前沟通场景，与场景选择器联动 */
  scene: { type: String, default: 'daily' },
  /** 该场景的历史文本（原文 + 摘要拼接），用于把常问项提前 */
  historyText: { type: String, default: '' }
})

const emit = defineEmits(['adopt'])

const { isDone, toggle } = useChecklist()

const playbook = computed(() => getPlaybook(props.scene))

/**
 * 必问项按「你最近反复问到的类型」排序。
 * 保留原始下标：勾选状态按「场景:原下标」存储，重排后仍要指回同一项。
 */
const rankedQuestions = computed(() => rankQuestions(playbook.value.questions, props.historyText))

/** 条目键带场景前缀，切换场景后各场景的勾选状态互不干扰 */
function itemKey (index) {
  return `${props.scene}:${index}`
}

const confirmedCount = computed(
  () => playbook.value.questions.filter((_, i) => isDone(itemKey(i))).length
)

/** 正在朗读的话术下标，-1 表示无 */
const speakingIndex = ref(-1)

/**
 * 朗读现成话术：与「我说给对方听」共用同一套 TTS，音色语速保持一致。
 * 再次点击同一条即停止，避免叠音。
 */
function speak (text, index) {
  if (speakingIndex.value === index && speechState.speaking) {
    stopSpeaking()
    speakingIndex.value = -1
    return
  }
  speakingIndex.value = index
  speakSmart(text, { voice: 'female', speed: 'normal', source: 'playbook' })
}
</script>

<style scoped>
.play {
  display: flex;
  flex-direction: column;
  gap: 22px;
}

/* 场景目标：用一句话说明「这场沟通要办成什么」，比堆问题更有用 */
.play__intent {
  margin: 0;
  padding: 12px 16px;
  background-color: var(--c-primary-soft);
  border-left: 3px solid var(--c-primary);
  border-radius: var(--radius);
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-text);
  line-height: 1.65;
}

.play__block {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
}

/* 必问清单 = 要问出口的事，用橙（与核对清单同一语义） */
.play__block--list {
  background-color: var(--c-quartary-soft);
  border-color: var(--t-apricot-border);

  .play__label {
    color: var(--c-quartary-text);
    border-bottom-color: #ffd9a0;
  }
}

/* 现成话术 = 可以直接说出口的话，用绿（与「我说给对方听」同一语义） */
.play__block--phrase {
  background-color: var(--c-accent-soft);
  border-color: var(--t-sage-border);

  .play__label {
    color: var(--c-accent-text);
    border-bottom-color: #b8e4d3;
  }
}

.play__label {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin: 0;
  padding-bottom: 7px;
  border-bottom: 1px solid var(--c-border);
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--c-text);
}

.play__count {
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  font-weight: 400;
  letter-spacing: 0.06em;
  color: var(--c-text-sub);
}

.play__note {
  margin: 0;
  font-size: var(--fs-small);
  color: var(--c-text-sub);
}

/* 必问清单：条目行而非卡片，用发丝线分隔 */
.play__list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.play__item {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  padding: 9px 0;
  border-bottom: 1px solid var(--c-border);
}

.play__item:last-child {
  border-bottom: 0;
}

/* 复选框：方角，不用药丸——与全站控件语言一致 */
.play__check {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 19px;
  height: 19px;
  margin-top: 2px;
  padding: 0;
  color: var(--c-surface);
  background-color: transparent;
  border: 1.5px solid var(--c-border-strong);
  border-radius: var(--radius-xs);
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.play__check:hover {
  border-color: var(--c-primary);
}

.play__check[aria-checked='true'] {
  background-color: var(--c-primary-btn);
  border-color: var(--c-primary-btn);
}

.play__check svg {
  width: 14px;
  height: 14px;
}

/* 复选框热区 19px → 40px，视觉框保持原样（同 ChecklistPanel 方案）。
   全断点生效：基线审计在 1440 桌面也检出 19×19，低于 WCAG 2.5.8 的 24px 下限；
   热区透明扩大不改变视觉密度，桌面鼠标与触屏都受益。 */
.play__check {
    position: relative;
    width: 40px;
    height: 40px;
    margin-top: -6px;
    border: 0;
    background-color: transparent;
  }

  .play__check::before {
    content: '';
    position: absolute;
    left: 50%;
    top: 50%;
    width: 19px;
    height: 19px;
    transform: translate(-50%, -50%);
    background-color: transparent;
    border: 1.5px solid var(--c-border-strong);
    border-radius: var(--radius-xs);
  }

  .play__check[aria-checked='true'] {
    border-color: transparent;
    background-color: transparent;
  }

  .play__check[aria-checked='true']::before {
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-btn);
  }

  .play__check svg {
    position: relative;
    z-index: 1;
  }

@media (max-width: 767px) {
  .play__item {
    gap: 7px;
  }
}

.play__text {
  font-size: var(--fs-body);
  line-height: 1.6;
  color: var(--c-text);
  transition: color 0.15s ease;
}

/* 已确认：字变淡并划掉，保留可读性 */
.play__text--done {
  color: var(--c-text-sub);
  text-decoration: line-through;
  text-decoration-color: var(--c-border-strong);
}

/* 常问标注：低调的小标签，只提示「这类你最近问得多」，不抢正文的注意力 */
.play__hot {
  flex: 0 0 auto;
  align-self: flex-start;
  padding: 1px 6px;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  letter-spacing: 0.06em;
  color: var(--c-text-sub);
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-xs);
  cursor: help;
}

/* 现成话术：引文式条目，字号大一点，因为要照着念 */
.play__phrases {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.phrase {
  padding: 12px 0 12px 14px;
  border-left: 2px solid var(--c-accent-soft);
  transition: border-color 0.15s ease;
}

.phrase:hover {
  border-left-color: var(--c-accent);
}

.phrase__text {
  margin: 0 0 9px;
  font-family: var(--font-display);
  font-size: var(--fs-large);
  line-height: 1.55;
  color: var(--c-text);
}

.phrase__acts {
  display: flex;
  gap: 8px;
}

.phrase__btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 34px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease;
}

.phrase__btn:hover {
  color: var(--c-text);
  border-color: var(--c-text-sub);
}

.phrase__btn--adopt {
  color: var(--c-accent);
  border-color: var(--c-accent);
}

.phrase__btn--adopt:hover {
  color: #ffffff;
  background-color: var(--c-accent);
}

.phrase__btn svg {
  width: 15px;
  height: 15px;
}

/* V4.6 手机端：剧本卡内「朗读 / 说这句」按钮触控高度 34 → 40 */
@media (max-width: 767px) {
  .phrase__btn {
    min-height: 40px;
  }
}
</style>
