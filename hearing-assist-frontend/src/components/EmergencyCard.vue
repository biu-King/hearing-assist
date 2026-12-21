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
        <button class="ec__btn ec__btn--danger" type="button" @click="openSms">
          短信报警 / 无声求助
        </button>
        <button class="ec__btn ec__btn--primary" type="button" :disabled="!speakText" @click="speak">
          朗读给旁边的人听
        </button>
        <button class="ec__btn" type="button" @click="mode = 'edit'">编辑</button>
        <button class="ec__btn" type="button" @click="close">关闭</button>
      </div>
    </template>

    <!-- 短信求助态：循证 P0-1（12110 公益短信报警 + 定位五要素），不自动发送，由用户确认 -->
    <template v-else-if="mode === 'sms'">
      <div class="ec__bar">
        <h2 id="ec-title" class="ec__title">无声短信求助</h2>
        <button class="ec__close" type="button" aria-label="返回卡面" @click="mode = 'view'">×</button>
      </div>

      <div class="ec__body ec-sms">
        <p class="ec-sms__warn">
          12110 是全国统一的公益短信报警号码，属于 110 的辅助（非紧急主）渠道，响应可能延迟；情况危急时请同时请身边人拨打 110 / 120。本工具只生成短信草稿，不会自动发送。
        </p>

        <div class="ec-sms__row">
          <span class="ec-sms__label">① 求助类型</span>
          <div class="ec-sms__chips">
            <button
              v-for="t in SMS_TYPES"
              :key="t.key"
              type="button"
              class="ec-sms__chip"
              :aria-pressed="smsType === t.key"
              @click="smsType = t.key"
            >{{ t.label }}</button>
          </div>
        </div>

        <div class="ec-sms__row">
          <span class="ec-sms__label">② 发送对象</span>
          <div class="ec-sms__chips">
            <button
              type="button"
              class="ec-sms__chip"
              :aria-pressed="targetKind === '12110'"
              @click="targetKind = '12110'"
            >12110 短信报警（公安）</button>
            <button
              type="button"
              class="ec-sms__chip"
              :aria-pressed="targetKind === 'contact'"
              :disabled="!contactDigits"
              @click="chooseContact"
            >紧急联系人{{ form.contactPhone ? ' ' + form.contactPhone : '（卡面未填写电话）' }}</button>
          </div>
        </div>

        <div class="ec-sms__row">
          <span class="ec-sms__label">③ 事发地址（五要素：地点）</span>
          <textarea
            v-model="manualAddress"
            class="ec__input ec__input--area"
            rows="2"
            placeholder="例如：XX 路 XX 号 XX 小区 3 栋 2 单元门口"
          ></textarea>
          <button type="button" class="ec-sms__loc" @click="locate">{{ locState }}</button>
        </div>

        <div class="ec-sms__row">
          <span class="ec-sms__label">④ 现场情况（五要素：事件 + 现场）</span>
          <textarea
            v-model="sceneDetail"
            class="ec__input ec__input--area"
            rows="3"
            placeholder="例如：突发胸痛呼吸困难；或交通事故有人受伤；嫌疑人是否还在现场、有无凶器……"
          ></textarea>
        </div>

        <div class="ec-sms__preview">
          <div class="ec-sms__preview-head">短信草稿预览（自动补齐时间、地点、事件、人物、现场；急救类自动带入病史）</div>
          <p class="ec-sms__msg">{{ smsMessage }}</p>
        </div>
      </div>

      <div class="ec__actions">
        <a class="ec__btn ec__btn--danger" :href="smsHref" @click="onSmsOpen">打开短信应用并填入</a>
        <button class="ec__btn ec__btn--primary" type="button" @click="copySms">
          {{ copied ? '✓ 已复制，去短信粘贴' : '复制短信全文' }}
        </button>
        <button class="ec__btn" type="button" @click="mode = 'view'">返回卡面</button>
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

/* ==================== 无声短信求助（循证 P0-1） ====================
   证据：AAR×华为 2022 调研中 34% 听障用户把紧急求助列为最难事项第二位；
   新华网/广州公安公开指引要求短信报警包含地址、时间、事件、人物、现场五要素。
   纯 Web 限制：不能后台发短信、不能保证唤起短信应用成功，因此始终提供复制兜底，
   且只生成草稿、由用户本人点击发送，避免任何「自动报警」的误导。 */
const SMS_TYPES = [
  { key: 'medical', label: '突发疾病/急救' },
  { key: 'accident', label: '交通事故/受伤' },
  { key: 'danger', label: '人身安全/正在发生危险' },
  { key: 'fire', label: '火灾/燃气泄漏' },
  { key: 'other', label: '其他紧急情况' }
]

const smsType = ref('medical')
const targetKind = ref('12110')
const manualAddress = ref('')
const sceneDetail = ref('')
const coords = ref(null)
const locState = ref('获取当前定位（推荐，仍可手动补充门牌）')
const copied = ref(false)
let copyTimer = null

/** 从紧急卡联系人字段中提取手机号/座机，提取不到则禁用联系人通道 */
const contactDigits = computed(() => {
  const m = String(form.contactPhone || '').match(/1[3-9]\d{9}|0\d{2,3}-?\d{7,8}/)
  return m ? m[0] : ''
})

function openSms () {
  mode.value = 'sms'
}

function chooseContact () {
  if (contactDigits.value) targetKind.value = 'contact'
}

function locate () {
  if (!('geolocation' in navigator)) {
    locState.value = '当前浏览器不支持定位，请手动填写地址'
    return
  }
  locState.value = '正在定位…'
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      coords.value = {
        lat: pos.coords.latitude,
        lng: pos.coords.longitude,
        acc: Math.round(pos.coords.accuracy || 0)
      }
      locState.value = `✓ 已定位（精度约 ${coords.value.acc} 米），建议补充门牌号`
      try { navigator.vibrate && navigator.vibrate(80) } catch { /* 不支持震动时忽略 */ }
    },
    () => {
      coords.value = null
      locState.value = '定位失败或被拒绝，请直接手动填写详细地址'
    },
    { enableHighAccuracy: true, timeout: 9000, maximumAge: 30000 }
  )
}

function formatNow () {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日 ${p(d.getHours())}:${p(d.getMinutes())}`
}

const addressText = computed(() => {
  const parts = []
  if (manualAddress.value.trim()) parts.push(manualAddress.value.trim())
  if (coords.value) {
    const c = coords.value
    // 高德 URI 支持 wgs84 坐标自动转换，国内手机打开更稳定；同时保留原始经纬度供 110 定位
    parts.push(`定位${c.lat.toFixed(6)},${c.lng.toFixed(6)}（精度约${c.acc}米）`
      + `https://uri.amap.com/marker?position=${c.lng},${c.lat}&coordinate=wgs84&callnative=0`)
  }
  return parts.join('；')
})

/** 五要素短信草稿：时间/地点/事件/人物/现场，急救类追加血型、过敏、用药、病史 */
const smsMessage = computed(() => {
  const t = SMS_TYPES.find((x) => x.key === smsType.value) || SMS_TYPES[0]
  const name = String(form.name || '').trim()
  const age = String(form.age || '').trim()
  const who = [name || '一名听障人士', age].filter(Boolean).join('，')
  const lines = [
    '【紧急求助·我是听障人士，无法语音通话】',
    `时间：${formatNow()}`,
    `地点：${addressText.value || '【请填写具体地址：区/路/小区/楼栋门牌】'}`,
    `事件：${t.label}`,
    `人物：${who}，有听力障碍，不能接听电话。`,
    `现场：${sceneDetail.value.trim() || '【请补充：伤员情况、嫌疑人是否在现场等】'}`
  ]
  if (smsType.value === 'medical') {
    const med = []
    if (String(form.blood || '').trim()) med.push('血型' + String(form.blood).trim())
    if (String(form.allergies || '').trim()) med.push('过敏史：' + String(form.allergies).trim())
    if (String(form.medications || '').trim()) med.push('长期用药：' + String(form.medications).trim())
    if (String(form.conditions || '').trim()) med.push('病史：' + String(form.conditions).trim())
    if (med.length) lines.push('急救参考：' + med.join('；'))
  }
  if (targetKind.value === 'contact' && contactDigits.value) {
    lines.push(`（请同时协助联系紧急联系人：${String(form.contactName || '家属').trim()} ${contactDigits.value}）`)
  }
  lines.push('如需回话请发短信，谢谢！')
  return lines.join('\n')
})

const smsTarget = computed(() =>
  targetKind.value === 'contact' && contactDigits.value ? contactDigits.value : '12110'
)

const smsHref = computed(() => `sms:${smsTarget.value}?body=${encodeURIComponent(smsMessage.value)}`)

async function copySms () {
  const text = smsMessage.value
  let ok = false
  try {
    await navigator.clipboard.writeText(text)
    ok = true
  } catch {
    try {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      ok = document.execCommand('copy')
      document.body.removeChild(ta)
    } catch {
      ok = false
    }
  }
  if (ok) {
    copied.value = true
    try { navigator.vibrate && navigator.vibrate(60) } catch { /* 忽略 */ }
    clearTimeout(copyTimer)
    copyTimer = setTimeout(() => { copied.value = false }, 2200)
  }
}

function onSmsOpen () {
  // 部分浏览器对 sms: 链接无任何反馈，提示用户失败时走复制
  try { navigator.vibrate && navigator.vibrate([50, 40, 50]) } catch { /* 忽略 */ }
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

/* ---------- 短信求助态 ---------- */
.ec__btn--danger {
  color: #ffffff;
  background-color: #c1121f;
  border-color: #c1121f;
  text-decoration: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;

  &:hover {
    background-color: #a50f1b;
  }
}

.ec-sms {
  gap: 14px;
}

.ec-sms__warn {
  margin: 0;
  padding: 12px 14px;
  font-size: 15px;
  font-weight: 600;
  line-height: 1.65;
  color: #0b0d10;
  background-color: #ffd166;
  border-radius: 12px;
}

.ec-sms__row {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ec-sms__label {
  font-size: 15px;
  font-weight: 800;
  color: #c9d1d9;
}

.ec-sms__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ec-sms__chip {
  min-height: 44px;
  padding: 9px 15px;
  font-family: inherit;
  font-size: 15px;
  font-weight: 700;
  color: #ffffff;
  background-color: rgba(255, 255, 255, 0.1);
  border: 1.5px solid rgba(255, 255, 255, 0.38);
  border-radius: 999px;
  cursor: pointer;

  &[aria-pressed='true'] {
    color: #0b0d10;
    background-color: #ffd166;
    border-color: #ffd166;
  }

  &:disabled {
    opacity: 0.4;
    cursor: not-allowed;
  }
}

.ec-sms__loc {
  min-height: 46px;
  padding: 10px 14px;
  font-family: inherit;
  font-size: 15px;
  font-weight: 800;
  color: #0b0d10;
  background-color: #7dd3fc;
  border: 0;
  border-radius: 10px;
  cursor: pointer;

  &:active {
    background-color: #38bdf8;
  }
}

.ec-sms__preview {
  padding: 12px 14px;
  background-color: rgba(255, 255, 255, 0.06);
  border: 1px dashed rgba(255, 255, 255, 0.38);
  border-radius: 12px;
}

.ec-sms__preview-head {
  margin-bottom: 8px;
  font-size: 13px;
  line-height: 1.5;
  color: #9fb0c0;
}

.ec-sms__msg {
  margin: 0;
  font-size: 16px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
  color: #ffffff;
}
</style>
