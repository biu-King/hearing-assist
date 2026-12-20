<template>
  <div v-if="hasContent" class="corr" aria-live="polite">
    <!-- 脱敏提示：告诉用户有 N 处个人信息已被隐藏 -->
    <p v-if="maskedTypes.length" class="corr__mask" role="status">
      <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 4 6v6c0 4.4 3.4 8.4 8 9 4.6-.6 8-4.6 8-9V6z" /></svg>
      为保护隐私，已隐藏 {{ maskedTypes.length }} 处个人信息（{{ maskedTypes.join('、') }}）。
      <button v-if="recordId && hasRaw" type="button" @click="reveal">查看原文</button>
    </p>

    <!-- 纠错提示：逐条展示原文 → 纠正后，不静默覆盖 -->
    <div v-if="corrections.length" class="corr__list">
      <p class="corr__title">已按你的词库纠正 {{ corrections.length }} 处：</p>
      <ul>
        <li v-for="(c, i) in corrections" :key="i">
          <span class="corr__from">{{ c.from }}</span>
          <span class="corr__arrow" aria-hidden="true">→</span>
          <strong class="corr__to">{{ c.to }}</strong>
        </li>
      </ul>
    </div>

    <!-- 原文二次确认弹窗 -->
    <div v-if="showRaw" class="corr__modal" role="dialog" aria-modal="true" aria-label="查看原文">
      <div class="corr__modal-panel">
        <h3>确认查看未脱敏原文</h3>
        <p>原文可能包含手机号、身份证等敏感信息。请确认周围没有他人，再点击查看。</p>
        <pre class="corr__raw">{{ rawText }}</pre>
        <div class="corr__modal-actions">
          <button type="button" @click="showRaw = false">关闭</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { revealRaw } from '../api/extension.js'
import { toUserMessage } from '../utils/safeMessage.js'
import { confirmDialog } from '../composables/useConfirm.js'
import { toastError } from '../composables/useToast.js'

const props = defineProps({
  correctionsJson: { type: String, default: '' },
  maskedTypes: { type: Array, default: () => [] },
  recordId: { type: [Number, String], default: null },
  hasRaw: { type: Boolean, default: false }
})

const showRaw = ref(false)
const rawText = ref('')

const corrections = computed(() => {
  if (!props.correctionsJson) return []
  try {
    const arr = JSON.parse(props.correctionsJson)
    return Array.isArray(arr) ? arr : []
  } catch (e) {
    return []
  }
})

const hasContent = computed(() => props.maskedTypes.length > 0 || corrections.value.length > 0)

async function reveal () {
  const ok = await confirmDialog({
    title: '查看未脱敏原文',
    message: '原文里可能含有手机号、地址等信息。请确认周围没有他人。',
    detail: '查看后会记一条操作日志，但不会记录原文内容。',
    confirmText: '确认查看'
  })
  if (!ok) return
  try {
    const data = await revealRaw(props.recordId)
    rawText.value = data.rawText || ''
    showRaw.value = true
  } catch (e) {
    toastError(toUserMessage(e.message, '读取原文失败，请稍后重试'))
  }
}
</script>

<style scoped lang="scss">
.corr { display: flex; flex-direction: column; gap: 12px; }

.corr__mask {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin: 0;
  padding: 11px 14px;
  font-size: var(--fs-small);
  font-weight: 600;
  line-height: 1.7;
  color: var(--c-primary-dark);
  background: var(--c-primary-soft);
  border: 0;
  border-left: 3px solid var(--c-primary);
  border-radius: var(--radius);

  svg { width: 17px; height: 17px; fill: currentColor; }

  button {
    margin-left: auto;
    min-height: 34px;
    padding: 0 11px;
    font-family: inherit;
    font-size: var(--fs-tiny);
    font-weight: 600;
    color: var(--c-primary-dark);
    background: transparent;
    border: 1px solid var(--c-primary);
    border-radius: var(--radius-sm);
    cursor: pointer;
  }
}

.corr__list {
  padding: 14px 16px;
  background: var(--c-surface-sunken);
  border: 0;
  border-radius: var(--radius);
}

.corr__title { margin: 0 0 8px; font-family: var(--font-display); font-size: var(--fs-body); font-weight: 600; color: var(--c-text); }

.corr__list ul { display: flex; flex-direction: column; gap: 0; margin: 0; padding: 0; list-style: none; }

/* 纠错条目：编校式条列，不用药丸胶囊 */
.corr__list li {
  display: inline-flex;
  align-items: baseline;
  gap: 8px;
  padding: 7px 0;
  background: transparent;
  border-bottom: 1px solid var(--c-border);
  font-size: var(--fs-small);
}

.corr__list li:first-child { border-top: 1px solid var(--c-border); }

.corr__from { color: var(--c-text-sub); text-decoration: line-through; }
.corr__arrow { color: var(--c-primary); }
.corr__to { color: var(--c-text); }

.corr__modal {
  position: fixed;
  inset: 0;
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background: rgba(23, 23, 26, 0.5);
}

.corr__modal-panel {
  width: min(520px, 100%);
  padding: 24px;
  background: var(--c-surface);
  border-radius: var(--radius);

  h3 { margin: 0 0 8px; font-size: var(--fs-h3); }
  p { margin: 0 0 14px; font-size: var(--fs-small); color: var(--c-text-sub); }
}

.corr__raw {
  max-height: 240px;
  overflow: auto;
  padding: 14px;
  font-size: var(--fs-body);
  white-space: pre-wrap;
  word-break: break-all;
  background: var(--c-surface-sunken);
  border-radius: var(--radius-sm);
}

.corr__modal-actions { display: flex; justify-content: flex-end; margin-top: 16px; }

.corr__modal-actions button {
  min-height: 44px;
  padding: 0 20px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 700;
  color: #fff;
  background: var(--c-primary-btn);
  border: 0;
  border-radius: var(--radius-sm);
  cursor: pointer;
}
</style>
