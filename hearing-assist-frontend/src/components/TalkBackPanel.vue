<template>
  <section class="talk" aria-labelledby="talk-title">
    <h2 id="talk-title" class="panel-title panel-title--talk">
      <span class="step step--talk" aria-hidden="true">
        <svg viewBox="0 0 24 24">
          <path d="M4 8.5h13" />
          <path d="M14.2 5.2 17.5 8.5 14.2 11.8" />
          <path d="M20 15.5H7" />
          <path d="M9.8 12.2 6.5 15.5 9.8 18.8" />
        </svg>
      </span>
      我说给对方听
    </h2>

    <p class="talk__lead">
      打字或选一句常用语，点「朗读」让设备把话大声说出来。不需要麦克风，也不上传您输入的文字。
    </p>

    <label class="field">
      <span class="field__label">要说的话</span>
      <textarea
        ref="inputEl"
        v-model="text"
        class="talk__input"
        rows="3"
        placeholder="例如：你好，我听力不好，请说慢一点，或者写下来给我看。"
        aria-describedby="talk-tip"
      ></textarea>
    </label>

    <div class="talk__rates" role="group" aria-label="朗读语速">
      <span class="talk__rates-label">语速</span>
      <div class="seg seg--compact">
        <button
          v-for="r in SPEECH_RATES"
          :key="r.key"
          class="seg__item"
          :class="{ 'seg__item--active': rateKey === r.key }"
          type="button"
          :aria-pressed="rateKey === r.key"
          @click="rateKey = r.key"
        >
          {{ r.label }}
        </button>
      </div>
    </div>

    <div class="talk__rates" role="group" aria-label="朗读音色">
      <span class="talk__rates-label">音色</span>
      <div class="seg seg--compact">
        <button
          v-for="v in VOICES"
          :key="v.key"
          class="seg__item"
          :class="{ 'seg__item--active': voice === v.key }"
          type="button"
          :aria-pressed="voice === v.key"
          @click="voice = v.key"
        >
          {{ v.label }}
        </button>
      </div>
    </div>

    <button
      class="btn btn--talk"
      type="button"
      :disabled="!canSpeak"
      @click="toggleSpeak"
    >
      <svg v-if="isMine" class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
        <rect x="6.5" y="6.5" width="11" height="11" rx="2.5" />
      </svg>
      <svg v-else class="btn-ico" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M4 9.4h3.2L11.4 6v12L7.2 14.6H4z" />
        <path d="M15.4 9.3a4 4 0 0 1 0 5.4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
        <path d="M18.1 6.7a7.6 7.6 0 0 1 0 10.6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
      </svg>
      {{ isMine ? '停止朗读' : '朗读给对方听' }}
    </button>

    <p v-if="!speechState.supported" class="talk__warn" role="status">
      当前浏览器不支持原生语音朗读，系统会自动改用服务端合成，请保持联网。
    </p>

    <div class="talk__phrases">
      <div class="talk__tabs" role="group" aria-label="常用语场景分类">
        <button
          v-for="g in PHRASE_GROUPS"
          :key="g.key"
          class="tab"
          :class="{ 'tab--active': groupKey === g.key }"
          type="button"
          :aria-pressed="groupKey === g.key"
          @click="groupKey = g.key"
        >
          {{ g.label }}
        </button>
      </div>

      <ul class="talk__chips">
        <li v-for="(p, i) in activeGroup.phrases" :key="`${activeGroup.key}-${i}`">
          <button class="chip-btn" type="button" @click="sayIt(p)">
            <span class="chip-btn__ico" aria-hidden="true">
              <svg viewBox="0 0 24 24">
                <path d="M4 9.4h3.2L11.4 6v12L7.2 14.6H4z" />
                <path d="M15.4 9.3a4 4 0 0 1 0 5.4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
              </svg>
            </span>
            <span class="chip-btn__text">{{ p }}</span>
          </button>
        </li>
      </ul>

      <p id="talk-tip" class="talk__tip">点一下常用语会立刻朗读，并填进上方输入框，可再修改。</p>
    </div>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { PHRASE_GROUPS } from '../data/phrases.js'
import { SPEECH_RATES, speakSmart, speechState, stopSpeaking } from '../utils/speech.js'

const props = defineProps({
  /** 要朗读的文字（由父组件持有，便于「采用回复建议」写入） */
  draft: { type: String, default: '' }
})

const emit = defineEmits(['update:draft'])

/** 输入框双向绑定（回写到父组件的 draft） */
const text = computed({
  get: () => props.draft,
  set: (v) => emit('update:draft', v)
})

const inputEl = ref('')
/** 语速档位 key：slow | normal | fast */
const rateKey = ref('normal')
/** 音色（M6）：female | male | xiaomei | xiaoyu */
const voice = ref('female')
/** 当前常用语分类 key */
const groupKey = ref(PHRASE_GROUPS[0].key)

const VOICES = [
  { key: 'female', label: '女声' },
  { key: 'male', label: '男声' }
]

const rate = computed(() => (SPEECH_RATES.find((r) => r.key === rateKey.value) || SPEECH_RATES[1]).rate)
const activeGroup = computed(
  () => PHRASE_GROUPS.find((g) => g.key === groupKey.value) || PHRASE_GROUPS[0]
)

const canSpeak = computed(() => text.value.trim() !== '')
/** 当前正在朗读的确实是本面板发起的（避免与「回复建议」的朗读状态串台） */
const isMine = computed(() => speechState.speaking && speechState.source === 'talkback')

/** 朗读 / 停止 */
function toggleSpeak () {
  if (isMine.value) {
    stopSpeaking()
    return
  }
  // M6：优先后端 TTS 保证 iOS / 微信内置浏览器可播放，失败回退浏览器原生
  speakSmart(text.value, { voice: voice.value, speed: rateKey.value, browserRate: rate.value, source: 'talkback' })
}

/** 点常用语：填入输入框并立刻朗读 */
function sayIt (phrase) {
  emit('update:draft', phrase)
  speakSmart(phrase, { voice: voice.value, speed: rateKey.value, browserRate: rate.value, source: 'talkback' })
}

/** 供父组件在「采用回复建议」后聚焦并滚动到此处 */
function focusInput () {
  const el = inputEl.value
  if (!el) return
  el.scrollIntoView({ behavior: 'smooth', block: 'center' })
  el.focus()
}

defineExpose({ focusInput })
</script>

<style scoped lang="scss">
/* 「我说给对方听」面板。
   顶部绿色标识条由外层 App.vue 的 .zone--talk 统一提供，
   这里不再重复画一条，避免两道色条叠在一起。 */
.talk {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* 语义色：本面板代表「我 → 对方」，用绿区别于「对方说」的蓝。
   实心绿底 + 白色图标 —— 形状（双向箭头）本身就能表意，
   不依赖颜色单独承载信息，大字屏与色弱模式同样可辨。 */
.panel-title .step--talk {
  color: #ffffff;
  background-color: var(--c-accent);
  border-color: var(--c-accent);

  svg {
    width: 20px;
    height: 20px;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.8;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
}

.talk__lead {
  font-size: var(--fs-small);
  line-height: 1.6;
  color: var(--c-text-sub);
}

.talk__input {
  width: 100%;
  min-height: 92px;
  padding: 13px 15px;
  font-family: var(--font-display);
  font-size: var(--fs-large);
  font-weight: 500;
  line-height: 1.6;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  resize: vertical;
  transition: border-color var(--dur) var(--ease), box-shadow var(--dur) var(--ease);

  &::placeholder {
    font-weight: 400;
    font-family: var(--font-sans);
    color: #8d959f;
  }

  /* 聚焦用绿色描边：这一块是「我说给对方听」，语义色与分区一致 */
  &:focus {
    border-color: var(--c-accent-text);
    box-shadow: 0 0 0 3px rgba(14, 159, 110, 0.18);
    outline: none;
  }
}

.talk__rates {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.talk__rates-label {
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-text-sub);
}

/* 三个语速档位在窄栏内更紧凑 */
.seg--compact .seg__item {
  min-height: 44px;
  padding: 0 14px;
  font-size: 16px;
}

.btn.btn--talk {
  width: 100%;
  background-color: var(--c-accent);
  border-color: var(--c-accent);
}

/* 两个 class 的特异性高于全局 .btn:disabled，
   禁用态要在这里单独压一次，否则靛青按钮会保持满色。 */
.btn.btn--talk:disabled {
  color: var(--c-text-sub);
  background-color: var(--c-surface-sunken);
  border-color: var(--c-border);
}

.btn.btn--talk:hover:not(:disabled) {
  background-color: var(--c-accent);
  filter: brightness(1.12);
}

.btn-ico {
  width: 22px;
  height: 22px;
  flex: none;
  fill: currentColor;
}

.talk__warn {
  padding: 12px 16px;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-warn);
  background-color: var(--c-warn-soft);
  border: 1px solid rgba(138, 100, 20, 0.35);
  border-radius: var(--radius-sm);
}

/* ---------- 常用语 ---------- */
.talk__phrases {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--c-border);
}

.talk__tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tab {
  min-height: 40px;
  padding: 0 14px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease, border-color 0.15s ease;

  &:hover {
    color: var(--c-accent);
    border-color: var(--c-accent);
  }

  &--active {
    /* 用深绿底而非亮绿：#0e9f6e 底上的白字只有 3.39:1（AA 不达标），
       #0a7d55 底上的白字 4.9:1，达到 AA。 */
    color: #ffffff;
    background-color: var(--c-accent-text);
    border-color: var(--c-accent-text);
  }

  &--active:hover {
    color: #ffffff;
  }
}

.talk__chips {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

/* ============================================================
   常用语条目：编辑式条目行，不用白卡片
   悬停时向右滑动 + 靛青竖线，提示可点击朗读
   ============================================================ */
.chip-btn {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  padding: 11px 10px 11px 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 500;
  line-height: 1.6;
  text-align: left;
  color: var(--c-text);
  background-color: transparent;
  border: 0;
  border-bottom: 1px solid var(--c-border);
  border-radius: 0;
  cursor: pointer;
  transition: color 0.16s var(--ease), transform 0.16s var(--ease-out),
    background-color 0.16s var(--ease);

  &:hover {
    color: var(--c-accent);
    background-color: rgba(255, 253, 249, 0.75);
    transform: translateX(3px);
  }

  /* 悬停时左侧浮出一条靛青竖线 */
  &::before {
    content: '';
    position: absolute;
    left: 0;
    top: 50%;
    width: 2px;
    height: 0;
    background-color: var(--c-accent);
    transition: height 0.18s var(--ease-out), top 0.18s var(--ease-out);
  }

  &:hover::before {
    top: 18%;
    height: 64%;
  }

  /* 喇叭图标：默认淡墨，悬停才转靛青。
     每行都亮一个蓝喇叭会变成重复色点，反而抢正文。 */
  &__ico {
    flex: 0 0 auto;
    width: 16px;
    height: 16px;
    margin-top: 3px;
    color: var(--c-text-sub);
    fill: currentColor;
    opacity: 0.55;
    transition: color 0.16s var(--ease), opacity 0.16s var(--ease);

    svg {
      display: block;
      width: 100%;
      height: 100%;
    }
  }

  &:hover &__ico {
    color: var(--c-accent);
    opacity: 1;
  }

  &__text {
    flex: 1 1 auto;
  }
}

.talk__tip {
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-text-sub);
}
</style>
