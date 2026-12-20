<template>
  <div v-if="open" class="ec" role="dialog" aria-modal="true" aria-labelledby="ec-title">
    <!-- 展示态：给陌生人（医生、店员、路人）看的大字卡 -->
    <template v-if="mode === 'view'">
      <div class="ec__bar">
        <h2 id="ec-title" class="ec__title">紧急沟通卡</h2>
        <button ref="closeBtn" class="ec__close" type="button" aria-label="关闭紧急卡" @click="close">×</button>
      </div>

      <div class="ec__body">
        <p class="ec__banner">我是听障人士，请写字或说慢一点，谢谢。</p>

        <div v-for="row in visibleRows" :key="row.key" class="ec__row">
          <span class="ec__label">{{ row.label }}</span>
          <span class="ec__value">{{ row.value }}</span>
        </div>

        <p v-if="!visibleRows.length" class="ec__empty">
          还没有填写内容。点下面的「编辑」填好姓名、过敏、用药和联系人，
          遇到突发情况时这张卡能替你说话。
        </p>
      </div>

      <div class="ec__actions">
        <button class="ec__btn ec__btn--primary" type="button" :disabled="!speakText" @click="speak">
          朗读给旁边的人听
        </button>
        <button class="ec__btn" type="button" @click="mode = 'edit'">编辑</button>
        <button class="ec__btn" type="button" @click="close">关闭</button>
      </div>
    </template>

    <!-- 编辑态：字段尽量少，填完就能用 -->
    <template v-else>
      <div class="ec ec__edit-wrap">
        <div class="ec__bar">
          <h2 id="ec-title" class="ec__title">编辑紧急沟通卡</h2>
          <button class="ec__close" type="button" aria-label="返回展示" @click="mode = 'view'">×</button>
        </div>

        <div class="ec__form">
          <label v-for="f in FIELDS" :key="f.key" class="ec__field">
            <span class="ec__field-label">{{ f.label }}</span>
            <textarea
              v-if="f.multiline"
              v-model="form[f.key]"
              class="ec__input ec__input--area"
              rows="2"
              :placeholder="f.placeholder"
            ></textarea>
            <input
              v-else
              v-model="form[f.key]"
              class="ec__input"
              type="text"
              :inputmode="f.key === 'contactPhone' ? 'tel' : 'text'"
              :placeholder="f.placeholder"
            />
          </label>
        </div>

        <p v-if="saveState" class="ec__hint">{{ saveState }}</p>

        <div class="ec__actions">
          <button class="ec__btn ec__btn--primary" type="button" @click="save">保存</button>
          <button class="ec__btn" type="button" @click="mode = 'view'">返回</button>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { fetchEmergencyCard, saveEmergencyCard } from '../api/extension.js'
import { speakSmart, stopSpeaking } from '../utils/speech.js'

const props = defineProps({
  open: { type: Boolean, default: false }
})
const emit = defineEmits(['update:open'])

/** localStorage 键：离线优先，没网也能打开这张卡 */
const STORAGE_KEY = 'hearing_emergency_card_v1'

/**
 * 字段定义参考了开源 AAC 项目 Cboard 的「信息以条目为中心」思路：
 * 旁人只需要一眼找到过敏、用药、联系人这三件事，其余都可以放后面。
 */
const FIELDS = [
  { key: 'name', label: '姓名', placeholder: '例如：李小明' },
  { key: 'age', label: '年龄 / 出生年份', placeholder: '例如：24 岁 / 2002 年' },
  { key: 'blood', label: '血型', placeholder: '例如：O 型（不确定可不填）' },
  { key: 'allergies', label: '过敏（重要）', placeholder: '例如：青霉素过敏', multiline: true },
  { key: 'medications', label: '长期用药', placeholder: '例如：每天早晚各一片降压药', multiline: true },
  { key: 'conditions', label: '病史', placeholder: '例如：高血压、哮喘、癫痫', multiline: true },
  { key: 'contactName', label: '紧急联系人', placeholder: '例如：妈妈 / 王芳' },
  { key: 'contactPhone', label: '联系电话', placeholder: '例如：13800000000' },
  { key: 'note', label: '补充说明', placeholder: '例如：我戴助听器，请面对我说话', multiline: true }
]

const form = reactive({})
FIELDS.forEach((f) => { form[f.key] = '' })

const mode = ref('view')
const saveState = ref('')
const closeBtn = ref(null)
/** 本机有未同步到服务端的修改 */
let dirty = false

const visibleRows = computed(() =>
  FIELDS.filter((f) => String(form[f.key] || '').trim())
    .map((f) => ({ key: f.key, label: f.label, value: String(form[f.key]).trim() }))
)

/** 朗读文本：把条目按「标签：值」串起来，旁人听着也能抓到重点 */
const speakText = computed(() => {
  const parts = ['我是听障人士，请看我的紧急沟通卡。']
  visibleRows.value.forEach((r) => parts.push(`${r.label}：${r.value}`))
  return visibleRows.value.length ? parts.join('。') : ''
})

function loadLocal () {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return false
    const obj = JSON.parse(raw)
    FIELDS.forEach((f) => { form[f.key] = obj[f.key] == null ? '' : String(obj[f.key]) })
    return true
  } catch (e) {
    return false
  }
}

function writeLocal () {
  try {
    const obj = {}
    FIELDS.forEach((f) => { obj[f.key] = String(form[f.key] || '').trim() })
    localStorage.setItem(STORAGE_KEY, JSON.stringify(obj))
  } catch (e) {
    // 隐私模式下 localStorage 可能不可写：不影响本次使用
  }
}

/** 打开时先用本机数据渲染（断网可用），再尝试和服务端对齐 */
async function syncFromServer () {
  try {
    const data = await fetchEmergencyCard()
    const content = data && data.contentJson ? JSON.parse(data.contentJson) : null
    if (!content) return
    // 本机已有内容且未同步过时，以本机为准，避免覆盖刚填的修改
    if (loadLocal() && dirty) return
    const hasServerValue = FIELDS.some((f) => String(content[f.key] || '').trim())
    if (!hasServerValue) return
    FIELDS.forEach((f) => { form[f.key] = content[f.key] == null ? '' : String(content[f.key]) })
    writeLocal()
  } catch (e) {
    // 断网或未登录：本机数据照常展示
  }
}

async function save () {
  writeLocal()
  dirty = false
  saveState.value = '已保存在本机'
  try {
    await saveEmergencyCard(JSON.stringify({ ...form }))
    saveState.value = '已保存，换设备登录后自动同步'
  } catch (e) {
    dirty = true
    saveState.value = '已保存在本机；联网后会自动同步到账号'
  }
}

function speak () {
  if (!speakText.value) return
  speakSmart(speakText.value, { voice: 'female', speed: 'slow', browserRate: 0.9, source: 'talkback' })
}

function close () {
  stopSpeaking()
  mode.value = 'view'
  saveState.value = ''
  emit('update:open', false)
}

function onKeydown (e) {
  if (e.key === 'Escape') {
    if (mode.value === 'edit') mode.value = 'view'
    else close()
  }
}

watch(() => props.open, async (v) => {
  if (v) {
    mode.value = 'view'
    saveState.value = ''
    loadLocal()
    document.addEventListener('keydown', onKeydown)
    await nextTick()
    closeBtn.value && closeBtn.value.focus()
    syncFromServer()
  } else {
    document.removeEventListener('keydown', onKeydown)
    stopSpeaking()
  }
})

onBeforeUnmount(() => document.removeEventListener('keydown', onKeydown))
</script>

<style scoped lang="scss">
/* 全屏高对比卡：给陌生人看的界面，不追求好看，只追求一眼看清。
   深底白字（#0b0d10 / #ffffff）对比度约 19:1，远超 7:1 要求。 */
.ec {
  position: fixed;
  inset: 0;
  z-index: 1200;
  display: flex;
  flex-direction: column;
  padding: max(16px, env(safe-area-inset-top)) 16px max(16px, env(safe-area-inset-bottom));
  color: #ffffff;
  background-color: #0b0d10;
  overflow-y: auto;
}

.ec__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex: none;
  padding-bottom: 12px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.18);
}

.ec__title {
  margin: 0;
  font-size: clamp(20px, 3vw, 28px);
  font-weight: 800;
  letter-spacing: 0.02em;
}

.ec__close {
  width: 48px;
  height: 48px;
  font-size: 30px;
  line-height: 1;
  color: #ffffff;
  background: transparent;
  border: 1px solid rgba(255, 255, 255, 0.4);
  border-radius: 12px;
  cursor: pointer;
}

.ec__body {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 18px 0;
}

/* 第一行永远是身份说明：对方知道「为什么要看这张卡」，才会耐心读完 */
.ec__banner {
  margin: 0;
  padding: 14px 16px;
  font-size: clamp(18px, 2.4vw, 24px);
  font-weight: 700;
  line-height: 1.5;
  color: #0b0d10;
  background-color: #ffd166;
  border-radius: 12px;
}

.ec__row {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 0;
  border-bottom: 1px solid rgba(255, 255, 255, 0.14);
}

.ec__label {
  font-size: clamp(14px, 1.6vw, 18px);
  font-weight: 600;
  color: #c9d1d9;
}

.ec__value {
  font-size: clamp(24px, 4vw, 40px);
  font-weight: 800;
  line-height: 1.3;
  word-break: break-word;
}

.ec__empty {
  margin: 0;
  font-size: clamp(16px, 2vw, 20px);
  line-height: 1.7;
  color: #c9d1d9;
}

.ec__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  flex: none;
  padding-top: 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.18);
}

.ec__btn {
  flex: 1 1 160px;
  min-height: 56px;
  padding: 0 18px;
  font-family: inherit;
  font-size: clamp(16px, 2vw, 20px);
  font-weight: 700;
  color: #ffffff;
  background-color: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.4);
  border-radius: 12px;
  cursor: pointer;

  &:hover {
    background-color: rgba(255, 255, 255, 0.2);
  }

  &--primary {
    color: #0b0d10;
    background-color: #ffd166;
    border-color: #ffd166;
  }

  &:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }
}

/* ---------- 编辑态 ---------- */
.ec__edit-wrap {
  gap: 12px;
}

.ec__form {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 0;
}

.ec__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ec__field-label {
  font-size: 15px;
  font-weight: 700;
  color: #c9d1d9;
}

.ec__input {
  width: 100%;
  min-height: 48px;
  padding: 10px 12px;
  font-family: inherit;
  font-size: 17px;
  color: #0b0d10;
  background-color: #ffffff;
  border: 1px solid #8d959f;
  border-radius: 10px;

  &--area {
    resize: vertical;
  }

  &:focus {
    outline: 3px solid #ffd166;
    outline-offset: 1px;
  }
}

.ec__hint {
  margin: 0;
  font-size: 14px;
  color: #ffd166;
}
</style>
