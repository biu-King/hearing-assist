<template>
  <section class="terms" aria-labelledby="terms-title">
    <header class="terms__head">
      <h2 id="terms-title" class="panel-title">我的词库</h2>
      <p class="terms__lead">
        把容易识别错的药名、人名、地址加进来，系统会自动纠正同音错字，并标注"原文 → 纠正后"。
      </p>
    </header>

    <form class="terms__form" @submit.prevent="submit">
      <label class="terms__field">
        <span>正确写法</span>
        <input v-model="form.term" type="text" placeholder="例如：二甲双胍" maxlength="40" required />
      </label>
      <label class="terms__field">
        <span>容易听错/识别错的写法（用逗号分隔）</span>
        <input v-model="aliasesText" type="text" placeholder="例如：二甲双瓜, 二甲双呱" />
      </label>
      <label class="terms__field terms__field--cat">
        <span>类别</span>
        <select v-model="form.category">
          <option value="MEDICINE">药品</option>
          <option value="PERSON">人名</option>
          <option value="PLACE">地名</option>
          <option value="ORG">机构</option>
          <option value="OTHER">其他</option>
        </select>
      </label>
      <button class="terms__add" type="submit" :disabled="saving || !form.term.trim()">
        {{ saving ? '添加中…' : '添加词条' }}
      </button>
    </form>

    <p v-if="error" class="terms__error" role="alert">{{ error }}</p>

    <ul class="terms__list">
      <li v-for="t in terms" :key="t.id" class="terms__item">
        <div class="terms__item-main">
          <strong>{{ t.term }}</strong>
          <span class="terms__cat">{{ categoryLabel(t.category) }}</span>
          <span v-if="t.hitCount" class="terms__hits">已纠正 {{ t.hitCount }} 次</span>
        </div>
        <p class="terms__aliases">{{ aliasesOf(t) || '（未设置易混写法）' }}</p>
        <button class="terms__del" type="button" :aria-label="`删除 ${t.term}`" @click="remove(t)">删除</button>
      </li>
    </ul>
    <p v-if="!terms.length && !loading" class="terms__empty">
      词库还是空的。添加几个专有名词后，就医买药时的识别准确度会明显提升。
    </p>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { addTerm, deleteTerm, listTerms } from '../api/extension.js'
import { toUserMessage } from '../utils/safeMessage.js'
import { confirmDialog } from '../composables/useConfirm.js'
import { toastError, toastSuccess } from '../composables/useToast.js'

const terms = ref([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const aliasesText = ref('')
const form = ref({ term: '', category: 'MEDICINE' })

const categoryNames = {
  MEDICINE: '药品', PERSON: '人名', PLACE: '地名', ORG: '机构', OTHER: '其他'
}
function categoryLabel (k) { return categoryNames[k] || '其他' }

function aliasesOf (t) {
  try {
    const arr = JSON.parse(t.aliases || '[]')
    return Array.isArray(arr) ? arr.join('、') : ''
  } catch (e) {
    return ''
  }
}

async function load () {
  loading.value = true
  try {
    terms.value = await listTerms()
  } catch (e) {
    error.value = toUserMessage(e.message)
  } finally {
    loading.value = false
  }
}

async function submit () {
  saving.value = true
  error.value = ''
  try {
    const aliases = aliasesText.value.split(/[,，、\s]+/).map((s) => s.trim()).filter(Boolean)
    const created = await addTerm({ ...form.value, aliases })
    terms.value.unshift(created)
    form.value.term = ''
    aliasesText.value = ''
    toastSuccess('词条已添加，之后识别到时会自动纠正')
  } catch (e) {
    error.value = toUserMessage(e.message)
  } finally {
    saving.value = false
  }
}

async function remove (t) {
  const ok = await confirmDialog({
    title: '删除词条',
    message: `确定删除词条「${t.term}」吗？`,
    detail: '删除后，这个词不会再被自动纠正。',
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return
  try {
    await deleteTerm(t.id)
    terms.value = terms.value.filter((x) => x.id !== t.id)
    toastSuccess('词条已删除')
  } catch (e) {
    error.value = toUserMessage(e.message)
    toastError(toUserMessage(e.message, '删除失败，请稍后重试'))
  }
}

onMounted(load)
defineExpose({ load })
</script>

<style scoped lang="scss">
.terms { display: flex; flex-direction: column; gap: 18px; }
.terms__head { display: flex; flex-direction: column; gap: 8px; }
.terms__lead { margin: 0; font-size: var(--fs-small); line-height: 1.6; color: var(--c-text-sub); }

.terms__form {
  display: grid;
  grid-template-columns: 1fr 1fr auto auto;
  gap: 12px;
  align-items: end;
  padding: 14px 0;
  background: transparent;
  border-top: 1px solid var(--c-border);
  border-bottom: 1px solid var(--c-border);
  border-radius: 0;

  @media (max-width: 767px) { grid-template-columns: 1fr; }
}

.terms__field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--c-text-sub);

  input, select {
    min-height: 40px;
    padding: 0 10px;
    font-family: inherit;
    font-size: var(--fs-body);
    color: var(--c-text);
    background: transparent;
    border: 0;
    border-bottom: 1px solid var(--c-border-strong);
    border-radius: 0;
  }
}

.terms__add {
  min-height: 40px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: #fff;
  background: var(--c-primary-btn);
  border: 0;
  border-radius: var(--radius-sm);
  cursor: pointer;
  &:disabled {
    color: var(--c-text-sub);
    background: var(--c-surface-sunken);
    border: 1px solid var(--c-border);
    cursor: not-allowed;
  }
}

.terms__error { color: var(--c-danger-dark); font-size: var(--fs-small); }

.terms__list { display: flex; flex-direction: column; gap: 0; margin: 0; padding: 0; list-style: none; }

.terms__item {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 90px 12px 0;
  background: transparent;
  border: 0;
  border-bottom: 1px solid var(--c-border);
  border-radius: 0;
}

.terms__item-main { display: flex; align-items: center; gap: 9px; flex-wrap: wrap; font-size: var(--fs-body); }
.terms__cat { padding: 1px 8px; font-size: var(--fs-tiny); font-weight: 600; color: var(--c-primary-dark); background: var(--c-primary-soft); border-radius: 2px; }
.terms__hits { font-size: var(--fs-tiny); color: var(--c-text-sub); }
.terms__aliases { margin: 0; font-size: var(--fs-small); color: var(--c-text-sub); }

.terms__del {
  position: absolute;
  top: 50%;
  right: 0;
  transform: translateY(-50%);
  min-height: 36px;
  padding: 0 11px;
  font-family: inherit;
  font-size: var(--fs-tiny);
  font-weight: 600;
  color: var(--c-danger-dark);
  background: transparent;
  border: 1px solid rgba(168, 52, 42, 0.32);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.terms__empty { font-size: var(--fs-small); color: var(--c-text-sub); }
</style>
