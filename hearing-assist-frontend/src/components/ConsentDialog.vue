<template>
  <div class="consent" role="dialog" aria-modal="true" aria-labelledby="consent-title">
    <div class="consent__box">
      <h2 id="consent-title" class="consent__title">
        使用前请了解：关于声音与隐私
      </h2>

      <div class="consent__body">
        <p>为了让您看清对方说了什么，本工具会做以下几件事：</p>
        <ol class="consent__list">
          <li>在您点击「开始录音」后，录制周围的声音；</li>
          <li>把录音上传到 <strong>{{ speechProvider }}</strong>，由它把语音转成文字；</li>
          <li>把识别出的文字发送给 <strong>{{ llmProvider }}</strong> 的大模型服务，自动整理出时间、地点、核心诉求和待办；</li>
          <li>把识别文字与整理结果保存在 <strong>本机数据库</strong>，用于「历史记录」回顾。</li>
        </ol>
        <p>
          除上述用途外，录音与文字<strong>不会</strong>用于其他目的，也<strong>不会</strong>出售或分享给第三方。
        </p>
        <p class="consent__note">
          涉及第三方服务与技术说明：语音识别由 {{ speechProvider }} 提供；文字整理由
          {{ llmProvider }} 的大模型服务完成<template v-if="primaryModel">，当前使用的模型是
          <code>{{ primaryModel }}</code></template>。<template v-if="backupModels.length">
            若它暂时不可用，系统会自动改用 <code>{{ backupModels.join('、') }}</code>。
          </template>
          当智能服务不可用时，要点提炼与沟通建议会改由本地规则从原话中提取关键信息，
          此时功能仍可使用，但结果仅基于原文匹配，请结合原话判断。
          您可以随时点击页面右上角的「隐私说明」重新查看本内容。
        </p>
      </div>

      <div class="consent__actions">
        <template v-if="reviewOnly">
          <button class="btn" @click="$emit('close')">关闭</button>
        </template>
        <template v-else>
          <button class="btn" @click="$emit('agree')">我已知晓并同意</button>
          <button class="btn btn--ghost" @click="$emit('decline')">不同意，暂不使用</button>
        </template>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { fetchDisclosure } from '../api/extension.js'

defineProps({
  /** true = 仅回顾隐私说明（已同意过），只显示关闭按钮 */
  reviewOnly: { type: Boolean, default: false }
})

defineEmits(['agree', 'decline', 'close'])

/**
 * 第三方与模型信息。
 *
 * 从后端取当前真实配置，而不是在文案里写死：
 * 使用声明是一句对用户的承诺，写死的模型名一旦后台换配置就成了假话。
 * 取不到时退回保守的通用表述——宁可少说，也不能说错。
 */
const disclosure = ref(null)

const speechProvider = computed(() => {
  const v = disclosure.value && disclosure.value.speechProvider
  return v || '百度智能云'
})

const llmProvider = computed(() => {
  const list = (disclosure.value && disclosure.value.llmProviders) || []
  return list.length ? list.join('、') : '百度智能云'
})

const primaryModel = computed(() => {
  const models = (disclosure.value && disclosure.value.models) || []
  const hit = models.find((m) => m.primary) || models[0]
  return hit ? hit.model : ''
})

const backupModels = computed(() => {
  const models = (disclosure.value && disclosure.value.models) || []
  const hit = models.find((m) => m.primary) || models[0]
  if (!hit) return []
  // 只列同一家供应商的备用模型：换供应商属于另一套账本，不在这里承诺
  return models
    .filter((m) => m.provider === hit.provider && m.model !== hit.model)
    .map((m) => m.model)
})

onMounted(async () => {
  try {
    disclosure.value = await fetchDisclosure()
  } catch (e) {
    // 取不到就退回通用表述，不打扰用户，也不显示任何错误细节
    disclosure.value = null
  }
})
</script>

<style scoped lang="scss">
.consent {
  position: fixed;
  inset: 0;
  z-index: 100;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background-color: rgba(24, 20, 16, 0.55);
  backdrop-filter: blur(6px);
  animation: riseIn 0.25s ease both;
}

.consent__box {
  display: flex;
  flex-direction: column;
  gap: 18px;
  width: min(820px, 100%);
  max-height: 90vh;
  padding: 34px 38px 30px;
  overflow-y: auto;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xl);
  /* 顶部一道墨线，像书刊的刊头横规 */
  border-top: 3px solid var(--c-text);
}

.consent__title {
  font-family: var(--font-display);
  font-size: var(--fs-h2);
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0.01em;
  color: var(--c-text);
}

.consent__body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  font-size: var(--fs-body);
  line-height: 1.8;
  color: var(--c-text);
}

.consent__list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding-left: 1.4em;

  li {
    padding-left: 4px;
  }
}

.consent__note {
  padding: 13px 16px;
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-text-sub);
  background-color: var(--c-surface-sunken);
  border: 0;
  border-left: 3px solid var(--c-border-strong);
  border-radius: var(--radius);

  /* 模型标识是给愿意深究的用户看的，不抢正文注意力 */
  code {
    font-family: var(--font-num);
    font-size: 0.92em;
    color: var(--c-text);
  }
}

.consent__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  justify-content: flex-end;
}

/* 手机端改为底部大卡片：标题/操作区固定，正文单独滚动。
   基线审计：360×800 下「我已知晓并同意」按钮位于 Y=1144，首屏完全不可见。 */
@media (max-width: 767px) {
  .consent {
    padding: 0;
    align-items: flex-end;
  }

  .consent__box {
    width: 100%;
    max-height: 94vh;
    gap: 14px;
    padding: 20px 18px calc(14px + env(safe-area-inset-bottom));
    overflow: hidden; /* 滚动交给 .consent__body，保证操作按钮常驻 */
    border-radius: var(--radius-lg) var(--radius-lg) 0 0;
  }

  .consent__title {
    flex: none;
    font-size: var(--fs-h3);
    line-height: 1.3;
  }

  .consent__body {
    flex: 1 1 auto;
    min-height: 0;
    gap: 10px;
    overflow-y: auto;
    overscroll-behavior: contain;
    -webkit-overflow-scrolling: touch;
    font-size: 15px;
    line-height: 1.7;
  }

  .consent__note {
    padding: 10px 12px;
    font-size: var(--fs-small);
  }

  .consent__actions {
    flex: none;
    flex-direction: column;
    gap: 10px;
    margin: 0;
    padding-top: 12px;
    border-top: 1px solid var(--c-border);
  }

  .consent__actions .btn {
    flex: 1 1 auto;
    width: 100%;
    min-height: 48px;
  }
}
</style>