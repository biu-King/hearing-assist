<template>
  <section class="conv" aria-label="本次沟通会话">
    <div class="conv__main">
      <!-- 深色时间胶囊：借鉴讯飞 AI 会议页的信息密度做法。
           把「什么时候开始的」放在一眼能看见的位置，
           同时承担进行中/已结束的状态区分，替代原先只有一个小圆点。 -->
      <span class="conv__stamp" :class="{ 'conv__stamp--done': conv.status !== 'OPEN' }">
        {{ stampText }}
      </span>
      <div class="conv__info">
        <p class="conv__title">
          <!-- 进行中给一个呼吸圆点：纯文字"进行中"看不出这次会话还活着，
               一个缓慢扩散的点能让状态在余光里也能感知。 -->
          <span v-if="conv.status === 'OPEN'" class="conv__live" aria-hidden="true">
            <span class="pulse-dot" />
          </span>
          {{ conv.status === 'OPEN' ? '本次沟通进行中' : '本次沟通已结束' }}
        </p>
        <p class="conv__meta">
          <!-- 有轮次却没有标题，说明主题生成没成功；此时说「还没有内容」会与
               「· 第 N 轮」自相矛盾，改成如实说明缺的是主题。 -->
          {{ conv.title || (conv.turnCount ? '本次沟通尚未生成主题' : '还没有内容，开始录音后会自动生成主题') }}
          <span v-if="conv.turnCount" class="conv__turns">· 第 {{ conv.turnCount }} 轮</span>
          <!-- V4.4：0 轮次的旧会话没有真实沟通过程，不展示「用时」（历史时长会造成噪音） -->
          <span v-if="conv.turnCount && durationText" class="conv__duration">· 用时 {{ durationText }}</span>
        </p>
      </div>
    </div>

    <div class="conv__actions">
      <button
        v-if="conv.status === 'OPEN'"
        class="conv__btn conv__btn--end"
        type="button"
        :disabled="busy || !conv.turnCount"
        @click="$emit('close')"
      >
        {{ busy ? '正在生成…' : '结束本次沟通' }}
      </button>
      <button
        v-else
        class="conv__btn"
        type="button"
        @click="$emit('new')"
      >
        开始新沟通
      </button>
    </div>

    <!-- 会话级三段式摘要卡片 -->
    <div v-if="summary" class="conv__summary" role="status">
      <p class="conv__summary-title">本次沟通要点</p>
      <div class="conv__summary-grid">
        <div>
          <h4>沟通过程</h4>
          <p>{{ summary.process || '—' }}</p>
        </div>
        <div>
          <h4>达成的结论</h4>
          <ul v-if="conclusions.length">
            <li v-for="(c, i) in conclusions" :key="i">{{ c }}</li>
          </ul>
          <p v-else>—</p>
        </div>
        <div>
          <h4>遗留事项</h4>
          <ul v-if="pending.length">
            <li v-for="(p, i) in pending" :key="i">{{ p }}</li>
          </ul>
          <p v-else>无</p>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { conversationDuration, formatStampDate } from '../utils/time.js'

const props = defineProps({
  conv: { type: Object, default: () => ({ status: 'OPEN', turnCount: 0, title: '' }) },
  busy: { type: Boolean, default: false }
})
defineEmits(['close', 'new'])

/** 解析后端返回的会话摘要 JSON 字符串 */
const summary = computed(() => {
  const raw = props.conv.summary
  if (!raw) return null
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch (e) {
    return null
  }
})
const conclusions = computed(() => {
  const v = summary.value?.conclusions
  return Array.isArray(v) ? v : []
})
const pending = computed(() => {
  const v = summary.value?.pending
  return Array.isArray(v) ? v : []
})

/** 深色胶囊上的时间：只显示月日与星期，与讯飞会议页同样的紧凑写法 */
const stampText = computed(() => formatStampDate(props.conv.startedAt, '本次沟通'))

/**
 * 会话时长：进行中算到当前，已结束算到 endedAt。
 * 数据源是后端已有的 startedAt/endedAt，不新增接口。
 */
const durationText = computed(() => {
  // 只返回时长本身（如 "8 分钟"）：模板里已经写了「用时」前缀，
  // 这里再拼一次会渲染成「用时 · 用时 8 分钟」。
  return conversationDuration(props.conv.startedAt, props.conv.endedAt)
})
</script>

<style scoped lang="scss">
.conv {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 20px;
  padding: 14px 18px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
}

.conv__main {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1 1 280px;
  min-width: 0;
}

/* 深色时间胶囊：借鉴讯飞 AI 会议页的时间标签做法。
   原来的小圆点只表达状态、不带信息；现在胶囊同时承担
   「什么时候开始的」与「进行中/已结束」两种信息。
   底色用墨色而非亮蓝，避免掉进通用 SaaS 模板的配色。 */
.conv__stamp {
  flex: none;
  display: inline-flex;
  align-items: center;
  min-height: 30px;
  padding: 0 11px;
  font-family: var(--font-num);
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 0.03em;
  color: var(--c-surface);
  background-color: var(--c-text);
  border-radius: var(--radius-pill);

  &--done {
    color: var(--c-bg);
    background-color: var(--c-text-sub);
  }
}

.conv__info { min-width: 0; }

.conv__title {
  margin: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--c-text);
}

/* 进行中的呼吸点：绿色 = 会话在正常推进，与"录音中"的红色区分开 */
.conv__live {
  display: inline-flex;
  align-items: center;
  color: var(--c-accent);
}

.conv__meta {
  margin: 2px 0 0;
  font-size: var(--fs-small);
  color: var(--c-text-sub);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 窄屏（360/414px）时，"轮数 · 用时 xx" 这一行会撑破容器越界。
   允许在分隔点处换行，其余仍保持单行省略。 */
.conv__duration {
  font-weight: 500;
  white-space: normal;
  overflow-wrap: break-word;
}

.conv__turns { font-weight: 600; }

/* 手机端：元信息允许正常折行。
   父级 .conv__meta 的 nowrap+ellipsis 会把「· 用时 8 小时」裁到视口外
   （基线审计：duration 右缘 R471 > 360），窄屏改为两行完整展示。 */
@media (max-width: 767px) {
  .conv__meta {
    white-space: normal;
    line-height: 1.5;
  }
}

.conv__btn {
  min-height: 40px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text);
  background: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease, border-color 0.15s ease;

  &:hover:not(:disabled) {
    color: var(--c-primary-dark);
    border-color: var(--c-primary);
  }

  &--end {
    color: #fff;
    background: var(--c-primary-btn);
    border-color: var(--c-primary-dark);
  }

  &--end:hover:not(:disabled) {
    color: #fff;
    background: var(--c-primary-dark);
  }

  /* 禁用态：不用整体 opacity 变淡。
     半透明的朱砂填充在纸色底上会糊成一块粉，看起来像渲染坏了；
     改退成「描边 + 淡墨字」，禁用与否一眼可辨。 */
  &:disabled {
    color: var(--c-text-sub);
    background: transparent;
    border-color: var(--c-border);
    cursor: not-allowed;
  }
}

.conv__summary {
  flex: 1 1 100%;
  padding-top: 14px;
  border-top: 1px solid var(--c-border);
}

.conv__summary-title {
  margin: 0 0 10px;
  font-family: var(--font-display);
  font-size: var(--fs-h3);
  font-weight: 600;
  color: var(--c-text);
}

.conv__summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 14px;

  h4 {
    margin: 0 0 6px;
    font-size: var(--fs-small);
    color: var(--c-primary-dark);
  }

  p, li {
    margin: 0 0 4px;
    font-size: var(--fs-small);
    line-height: 1.6;
    color: var(--c-text);
  }

  ul { margin: 0; padding-left: 18px; }
}
</style>
