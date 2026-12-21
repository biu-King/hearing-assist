<template>
  <section class="ce" aria-label="电话沟通护航">
    <div class="ce__notice">
      <strong>能力边界：</strong>浏览器无法采集运营商通话音频，本功能不做实时通话字幕。建议通话时开免提，用另一台设备配合「对方说」实时转写，或直接请对方改用短信沟通。
    </div>

    <div class="ce__steps" role="tablist" aria-label="电话护航三步">
      <button
        v-for="s in steps"
        :key="s.key"
        type="button"
        role="tab"
        class="ce__step"
        :aria-selected="tab === s.key"
        @click="tab = s.key"
      >
        <span class="ce__step-no" aria-hidden="true">{{ s.no }}</span>{{ s.label }}
      </button>
    </div>

    <!-- 第一步：拨打前预演 -->
    <div v-show="tab === 'prep'" role="tabpanel" aria-label="拨打前预演">
      <label class="ce__label" for="ce-goal">这通电话要办什么事？</label>
      <textarea
        id="ce-goal"
        v-model="goal"
        class="ce__textarea"
        rows="2"
        maxlength="800"
        placeholder="例如：致电银行申诉一笔可疑扣款，要求冻结并退款"
      ></textarea>

      <label class="ce__label" for="ce-context">补充背景（选填：单号、对方身份、已收到的短信）</label>
      <textarea
        id="ce-context"
        v-model="prepContext"
        class="ce__textarea"
        rows="2"
        maxlength="600"
        placeholder="例如：昨天收到扣款 399 元短信，尾号 8821 的卡"
      ></textarea>

      <div class="ce__actions">
        <button type="button" class="ce__btn ce__btn--primary" :disabled="prepLoading || !goal.trim()" @click="runPrep">
          {{ prepLoading ? '正在生成方案…' : '生成通话方案' }}
        </button>
      </div>
      <p class="ce__hint">智能生成约需 3–8 秒；模型不可用时自动提供通用模板，不会让你白等。</p>

      <div v-if="prep" class="ce__result">
        <div v-if="prep._degraded" class="ce__banner" role="status">
          {{ prep._degradedReason || '当前为通用模板结果（智能服务暂不可用）' }}
        </div>

        <div class="ce__card ce__card--speak">
          <div class="ce__card-title">① 开场直接照读</div>
          <p class="ce__big">{{ prep.opening }}</p>
          <div class="ce__mini-actions">
            <button type="button" class="ce__btn ce__btn--small" @click="speak(prep.opening)">🔊 大声朗读</button>
            <button type="button" class="ce__btn ce__btn--small" @click="copy(prep.opening, 'opening')">
              {{ copied === 'opening' ? '✓ 已复制' : '复制' }}
            </button>
          </div>
        </div>

        <div class="ce__card">
          <div class="ce__card-title">② 语音菜单 / 对方可能这样引导</div>
          <ul class="ce__list">
            <li v-for="(m, i) in prep.menuPredictions" :key="'m' + i">{{ m }}</li>
          </ul>
        </div>

        <div class="ce__card">
          <div class="ce__card-title">③ 必须问清的问题（点左侧方框标记「已问」）</div>
          <ul class="ce__checks">
            <li v-for="(q, i) in prep.questions" :key="'q' + i">
              <button
                type="button"
                class="ce__check"
                role="checkbox"
                :aria-checked="!!asked[i]"
                :aria-label="asked[i] ? '标记为未问' : '标记为已问'"
                @click="asked[i] = !asked[i]"
              >{{ asked[i] ? '✓' : '' }}</button>
              <span :class="{ 'is-done': asked[i] }">{{ q }}</span>
            </li>
          </ul>
        </div>

        <div class="ce__card">
          <div class="ce__card-title">④ 通话中逐字记录这些字段</div>
          <div class="ce__chips">
            <span v-for="(f, i) in prep.recordFields" :key="'f' + i" class="ce__chip">{{ f }}</span>
          </div>
        </div>

        <div class="ce__card ce__card--speak">
          <div class="ce__card-title">⑤ 请求改用文字渠道（可直接发送）</div>
          <p class="ce__big">{{ prep.textRequest }}</p>
          <div class="ce__mini-actions">
            <button type="button" class="ce__btn ce__btn--small" @click="speak(prep.textRequest)">🔊 朗读</button>
            <button type="button" class="ce__btn ce__btn--small" @click="copy(prep.textRequest, 'text')">
              {{ copied === 'text' ? '✓ 已复制' : '复制文本' }}
            </button>
          </div>
        </div>

        <div class="ce__card">
          <div class="ce__card-title">⑥ 拨打策略</div>
          <ul class="ce__list">
            <li v-for="(t, i) in prep.tips" :key="'t' + i">{{ t }}</li>
          </ul>
        </div>

        <div class="ce__actions">
          <button type="button" class="ce__btn ce__btn--ghost" @click="downloadPrep">导出方案为文本</button>
        </div>
      </div>
    </div>

    <!-- 第二步：通话中协助 -->
    <div v-show="tab === 'during'" role="tabpanel" aria-label="通话中协助">
      <p class="ce__label">没听清或需要对方配合时，点一下把这句话大声播给对方：</p>
      <div class="ce__phrases">
        <button v-for="p in duringPhrases" :key="p.text" type="button" class="ce__phrase" @click="speak(p.text)">
          <span class="ce__phrase-main">{{ p.text }}</span>
          <span class="ce__phrase-sub">{{ p.sub }} · 点击朗读</span>
        </button>
      </div>

      <label class="ce__label ce__label--gap" for="ce-quick">临时要点速记（自动保存在本浏览器，不上传）</label>
      <textarea
        id="ce-quick"
        v-model="quickNotes"
        class="ce__textarea"
        rows="5"
        placeholder="例如：工号 8821；周五 17 点前；退款 168 元"
      ></textarea>
      <div class="ce__actions">
        <button type="button" class="ce__btn ce__btn--ghost" @click="copy(quickNotes, 'notes')">
          {{ copied === 'notes' ? '✓ 已复制' : '复制速记' }}
        </button>
        <button type="button" class="ce__btn ce__btn--ghost" @click="tab = 'after'">去整理结果 →</button>
      </div>
    </div>

    <!-- 第三步：挂机后整理 -->
    <div v-show="tab === 'after'" role="tabpanel" aria-label="挂机后整理">
      <label class="ce__label" for="ce-notes">粘贴通话笔记、收到的短信或免提转写文本</label>
      <textarea
        id="ce-notes"
        v-model="notes"
        class="ce__textarea"
        rows="7"
        maxlength="4000"
        placeholder="例如：客服工号 8821，订单号 SF1234567890，说本周三之前退款 168 元到原支付账户，让我留意短信……"
      ></textarea>
      <div class="ce__actions">
        <button type="button" class="ce__btn ce__btn--primary" :disabled="extractLoading || !notes.trim()" @click="runExtract">
          {{ extractLoading ? '正在整理…' : '整理成工单与跟进文本' }}
        </button>
        <button type="button" class="ce__btn ce__btn--ghost" :disabled="!quickNotes.trim()" @click="notes = quickNotes">
          填入速记
        </button>
      </div>
      <p class="ce__hint">只依据你粘贴的内容整理，不编造；智能服务不可用时用本地规则抽取编号、金额和日期。</p>

      <div v-if="extract" class="ce__result">
        <div v-if="extract._degraded" class="ce__banner" role="status">
          {{ extract._degradedReason || '当前为本地规则整理结果，请逐字核对' }}
        </div>

        <div class="ce__facts">
          <div class="ce__fact"><span>对方机构</span><strong>{{ extract.org || '—' }}</strong></div>
          <div class="ce__fact"><span>编号</span><strong class="ce__mono">{{ extract.ticketNo || '—' }}</strong></div>
          <div class="ce__fact"><span>金额</span><strong class="ce__mono">{{ extract.amount || '—' }}</strong></div>
          <div class="ce__fact"><span>时限</span><strong class="ce__mono">{{ extract.deadline || '—' }}</strong></div>
          <div class="ce__fact"><span>联系方式</span><strong class="ce__mono">{{ extract.contact || '—' }}</strong></div>
        </div>

        <div class="ce__card">
          <div class="ce__card-title">关键事实</div>
          <ul class="ce__list">
            <li v-for="(f, i) in extract.keyFacts" :key="'k' + i">{{ f }}</li>
          </ul>
          <p v-if="!(extract.keyFacts && extract.keyFacts.length)" class="ce__empty">未抽取到成句事实，可补充更多原文后重试。</p>
        </div>

        <div class="ce__card">
          <div class="ce__card-title">待办（点左侧方框标记完成）</div>
          <ul class="ce__checks">
            <li v-for="(t, i) in extract.todos" :key="'td' + i">
              <button
                type="button"
                class="ce__check"
                role="checkbox"
                :aria-checked="!!done[i]"
                :aria-label="done[i] ? '标记为未完成' : '标记为已完成'"
                @click="done[i] = !done[i]"
              >{{ done[i] ? '✓' : '' }}</button>
              <span :class="{ 'is-done': done[i] }">{{ t }}</span>
            </li>
          </ul>
          <p v-if="!(extract.todos && extract.todos.length)" class="ce__empty">未识别到明确待办，可把对方要求逐条粘贴后重试。</p>
        </div>

        <div class="ce__card ce__card--speak">
          <div class="ce__card-title">可直接发送的跟进 / 确认文本</div>
          <p class="ce__follow">{{ extract.followUpText }}</p>
          <div class="ce__mini-actions">
            <button type="button" class="ce__btn ce__btn--small" @click="copy(extract.followUpText, 'follow')">
              {{ copied === 'follow' ? '✓ 已复制' : '复制文本' }}
            </button>
            <button type="button" class="ce__btn ce__btn--small" @click="speak(extract.followUpText)">🔊 朗读</button>
            <button type="button" class="ce__btn ce__btn--small" @click="downloadExtract">导出文本</button>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup>
import { ref, reactive, watch } from 'vue'
import { fetchCallEscort } from '../api/extension.js'
import { speakSmart } from '../utils/speech.js'

const steps = [
  { key: 'prep', no: '1', label: '拨打前预演' },
  { key: 'during', no: '2', label: '通话中协助' },
  { key: 'after', no: '3', label: '挂机后整理' }
]

const duringPhrases = [
  { text: '您好，我是听障人士，电话里听不清，请您说慢一点，重要信息请发短信给我，谢谢。', sub: '开场说明' },
  { text: '不好意思，我没听清，麻烦您重复一遍，或者把这句话用短信发给我。', sub: '没听清' },
  { text: '请稍等，我拿笔记一下……好了，请继续说。', sub: '需要记录时间' },
  { text: '请确认一下：您说的编号、金额和时间分别是多少？', sub: '核对关键信息' },
  { text: '我电话沟通不太方便，能否改用短信或文字消息沟通？我的号码就是本机。', sub: '请求转文字渠道' }
]

// 完全断网/接口异常时的前端内置兜底，结构与后端 prep 结果一致
const localPrepFallback = {
  opening: '您好，我是听障人士，电话里听不太清，麻烦您语速慢一点，重要的编号、金额和时间请用短信发给我，谢谢。',
  menuPredictions: ['欢迎致电，普通话服务请按 1', '业务咨询请按 0 转人工', '人工坐席忙，继续等待请稍候'],
  questions: [
    '请问本次业务的工单编号或受理编号是多少？',
    '请告诉我具体的办理截止时间和所需材料。',
    '涉及的费用或金额一共是多少？能否短信确认？',
    '刚才说的处理结果和承诺时限，能发条短信给我吗？',
    '如果到期未处理，我应该拨打哪个电话、报哪个编号跟进？'
  ],
  recordFields: ['客服工号', '工单/订单编号', '金额', '办理截止时间', '对方机构名称', '回拨电话'],
  textRequest: '我是听障人士，电话沟通有困难，麻烦将重要信息通过短信或 App 文字消息发给我，感谢理解。',
  tips: ['开免提，用另一台设备打开本工具实时转写', '编号、金额、时间逐字记录并向对方复述确认', '结束后立即粘贴短信或笔记，用「挂机后整理」生成跟进文本'],
  _degraded: true,
  _degradedReason: '当前网络不可用，已展示内置通用模板；联网后可生成针对性方案'
}

const DRAFT_KEY = 'ha_call_escort_draft'

function loadDraft () {
  try {
    return JSON.parse(localStorage.getItem(DRAFT_KEY) || '{}')
  } catch {
    return {}
  }
}

const draft = loadDraft()
const tab = ref('prep')
const goal = ref(draft.goal || '')
const prepContext = ref(draft.context || '')
const quickNotes = ref(draft.quickNotes || '')
const notes = ref(draft.notes || '')
const prep = ref(null)
const extract = ref(null)
const prepLoading = ref(false)
const extractLoading = ref(false)
const copied = ref('')
const asked = reactive({})
const done = reactive({})

watch([goal, prepContext, quickNotes, notes], () => {
  try {
    localStorage.setItem(DRAFT_KEY, JSON.stringify({
      goal: goal.value,
      context: prepContext.value,
      quickNotes: quickNotes.value,
      notes: notes.value
    }))
  } catch {
    // 隐私模式或存储已满时静默忽略：草稿只是便利功能
  }
})

function parseResult (res) {
  if (!res || !res.resultJson) throw new Error('返回内容为空')
  return typeof res.resultJson === 'string' ? JSON.parse(res.resultJson) : res.resultJson
}

async function runPrep () {
  if (!goal.value.trim() || prepLoading.value) return
  prepLoading.value = true
  try {
    const res = await fetchCallEscort('prep', { goal: goal.value.trim(), context: prepContext.value.trim() })
    prep.value = parseResult(res)
  } catch (e) {
    prep.value = { ...localPrepFallback, _degradedReason: `智能服务暂不可用（${e.message || '网络异常'}），已展示内置通用模板` }
  } finally {
    prepLoading.value = false
  }
}

/**
 * 本机最后一级降级：整理接口整体不可达（断网/超时/服务未更新）时，
 * 用与后端 escortExtractFallback 同语义的正则在浏览器内抽取。
 * 只整理原文真实出现的实体与句子，不做语义推断，避免幻觉。
 */
function localExtractFallback (rawNotes) {
  const text = rawNotes || ''
  const firstMatch = (re) => {
    const m = text.match(re)
    return m ? m[1].replace(/\s+/g, '') : ''
  }
  // 订单/工单类长编号优先于客服 4 位工号，避免把工号误当成主单号
  const ticketNo = firstMatch(/(?:订单号|工单号?|案件编号|受理编号|单号|编号)[是为：:\s]*([A-Za-z0-9-]{4,})/)
    || firstMatch(/(?:客服)?工号[是为：:\s]*([A-Za-z0-9-]{4,})/)
  const amount = firstMatch(/(\d+(?:\.\d{1,2})?\s*(?:万元|元|块))/)
  const deadline = firstMatch(/((?:\d{4}\s*[-/年]\s*)?\d{1,2}\s*[-/月]\s*\d{1,2}\s*[日号]?|(?:今天|明天|后天|本周[一二三四五日天]?|下周[一二三四五日天]?|\d+\s*个?工作日)(?:[之前以内]+)?)/)
  const contact = firstMatch(/(1[3-9]\d{9}|0\d{2,3}-?\d{7,8})/)

  const keyFacts = []
  const todos = []
  for (const rawLine of text.split(/[\r\n。；;！!？?]+/)) {
    const line = rawLine.replace(/\s+/g, ' ').trim()
    if (line.length < 4) continue
    if (keyFacts.length < 6) keyFacts.push(line.length > 60 ? line.slice(0, 60) : line)
    if (/(尽快|之前|以内|截止|记得|需要|重新|提交|还款|缴费|取药|复诊|办理|确认|联系|补交|上传)/.test(line) && todos.length < 6) {
      todos.push(line.length > 80 ? line.slice(0, 80) : line)
    }
  }

  let followUpText = '【电话沟通跟进】您好，关于本次沟通，我记录的信息如下：'
  if (ticketNo) followUpText += `编号 ${ticketNo}；`
  if (deadline) followUpText += `时限 ${deadline}；`
  if (amount) followUpText += `金额 ${amount}；`
  followUpText += '以上如有出入请以短信回复更正。我的诉求是：【请补充你要对方做的事】。因我是听障人士，后续请优先通过短信或文字消息联系，谢谢。'

  return {
    org: '', ticketNo, amount, deadline, contact,
    keyFacts, todos, followUpText,
    _degraded: true,
    _degradedReason: '网络或服务暂不可用，以下为本机规则抽取，请逐字核对'
  }
}

async function runExtract () {
  if (!notes.value.trim() || extractLoading.value) return
  extractLoading.value = true
  try {
    const res = await fetchCallEscort('extract', { notes: notes.value.trim() })
    extract.value = parseResult(res)
    Object.keys(done).forEach((k) => delete done[k])
  } catch (e) {
    extract.value = {
      ...localExtractFallback(notes.value.trim()),
      _degradedReason: `整理接口暂不可用（${e.message || '网络异常'}），已用本机规则整理，请逐字核对`
    }
    Object.keys(done).forEach((k) => delete done[k])
  } finally {
    extractLoading.value = false
  }
}

function speak (text) {
  if (!text) return
  try {
    speakSmart(text)
  } catch {
    // 朗读失败不阻断复制等其它操作
  }
}

async function copy (text, key) {
  if (!text) return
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
    copied.value = key
    setTimeout(() => { if (copied.value === key) copied.value = '' }, 1800)
  }
}

function downloadText (filename, text) {
  const blob = new Blob(['﻿' + text], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

function downloadPrep () {
  if (!prep.value) return
  const p = prep.value
  const lines = [
    '【电话沟通方案 · 听障辅助工具生成】',
    '',
    '■ 开场说明', p.opening, '',
    '■ 语音菜单预判', ...(p.menuPredictions || []).map((x) => '· ' + x), '',
    '■ 必问问题', ...(p.questions || []).map((x, i) => `${i + 1}. ${x}`), '',
    '■ 必记字段', (p.recordFields || []).join('、'), '',
    '■ 文字渠道请求语', p.textRequest, '',
    '■ 拨打策略', ...(p.tips || []).map((x) => '· ' + x), '',
    '提示：本方案由 AI 结合通用沟通经验生成，具体编号、金额、时间请以对方短信或书面确认为准。'
  ]
  downloadText('电话沟通方案.txt', lines.join('\n'))
}

function downloadExtract () {
  if (!extract.value) return
  const e = extract.value
  const lines = [
    '【电话沟通结果整理 · 听障辅助工具生成】',
    `对方机构：${e.org || '—'}`,
    `编号：${e.ticketNo || '—'}`,
    `金额：${e.amount || '—'}`,
    `时限：${e.deadline || '—'}`,
    `联系方式：${e.contact || '—'}`,
    '',
    '■ 关键事实', ...(e.keyFacts || []).map((x) => '· ' + x), '',
    '■ 待办', ...(e.todos || []).map((x) => '□ ' + x), '',
    '■ 跟进文本', e.followUpText, '',
    '提示：整理结果可能存在识别或模型误差，涉及金钱、时限的信息请逐字核对原始短信/凭证。'
  ]
  downloadText('电话沟通跟进.txt', lines.join('\n'))
}
</script>

<style scoped>
.ce {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ce__notice {
  padding: 10px 12px;
  font-size: var(--fs-small, 14px);
  line-height: 1.6;
  color: var(--c-text-sub, #475569);
  background: var(--c-surface-sunken, #f1f5f9);
  border: 1px solid var(--c-border, #e2e8f0);
  border-radius: var(--radius-md, 12px);
}

.ce__steps {
  display: flex;
  gap: 6px;
  padding: 4px;
  background: var(--c-surface-sunken, #f1f5f9);
  border: 1px solid var(--c-border, #e2e8f0);
  border-radius: var(--radius-pill, 999px);
}

.ce__step {
  flex: 1 1 0;
  min-width: 0;
  min-height: 40px;
  padding: 6px 8px;
  font-family: inherit;
  font-size: var(--fs-small, 14px);
  font-weight: 600;
  color: var(--c-text-sub, #64748b);
  background: transparent;
  border: 0;
  border-radius: var(--radius-pill, 999px);
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.ce__step[aria-selected='true'] {
  color: var(--c-primary-dark, #1d4ed8);
  background: var(--c-surface, #fff);
  box-shadow: var(--shadow-xs, 0 1px 2px rgba(15, 23, 42, 0.08));
}

.ce__step-no {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  margin-right: 5px;
  font-size: 12px;
  border-radius: 50%;
  background: rgba(37, 99, 235, 0.12);
  color: var(--c-primary-btn, #2563eb);
}

.ce__label {
  display: block;
  margin-bottom: 6px;
  font-size: var(--fs-small, 14px);
  font-weight: 700;
  color: var(--c-text, #0f172a);
}

.ce__label--gap {
  margin-top: 14px;
}

.ce__textarea {
  width: 100%;
  padding: 11px 12px;
  font-family: inherit;
  font-size: 16px; /* 防 iOS 聚焦自动放大 */
  line-height: 1.6;
  color: var(--c-text, #0f172a);
  background: var(--c-surface, #fff);
  border: 1.5px solid var(--c-border-strong, #cbd5e1);
  border-radius: var(--radius-md, 12px);
  resize: vertical;
  box-sizing: border-box;
}

.ce__textarea:focus {
  outline: none;
  border-color: var(--c-primary-btn, #2563eb);
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.14);
}

.ce__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}

.ce__btn {
  min-height: 42px;
  padding: 9px 18px;
  font-family: inherit;
  font-size: var(--fs-body, 15px);
  font-weight: 700;
  border-radius: var(--radius-md, 12px);
  cursor: pointer;
  transition: transform 0.12s ease, background 0.15s ease, opacity 0.15s ease;
}

.ce__btn:active {
  transform: scale(0.98);
}

.ce__btn--primary {
  color: #fff;
  background: var(--c-primary-btn, #2563eb);
  border: 1.5px solid transparent;
}

.ce__btn--primary:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.ce__btn--ghost {
  color: var(--c-primary-dark, #1d4ed8);
  background: var(--c-surface, #fff);
  border: 1.5px solid var(--c-primary-btn, #2563eb);
}

.ce__btn--small {
  min-height: 38px;
  padding: 7px 14px;
  font-size: var(--fs-small, 14px);
}

.ce__hint {
  margin: 8px 2px 0;
  font-size: var(--fs-tiny, 12.5px);
  line-height: 1.5;
  color: var(--c-text-sub, #64748b);
}

.ce__banner {
  padding: 9px 12px;
  font-size: var(--fs-small, 14px);
  line-height: 1.55;
  color: #92400e;
  background: #fef3c7;
  border: 1px solid #fcd34d;
  border-radius: var(--radius-md, 12px);
}

.ce__result {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 4px;
}

.ce__card {
  padding: 13px 14px;
  background: var(--c-surface, #fff);
  border: 1px solid var(--c-border, #e2e8f0);
  border-radius: var(--radius-lg, 16px);
}

.ce__card--speak {
  border-color: rgba(37, 99, 235, 0.35);
  background: linear-gradient(180deg, rgba(37, 99, 235, 0.05), var(--c-surface, #fff) 60%);
}

.ce__card-title {
  margin-bottom: 8px;
  font-size: var(--fs-small, 14px);
  font-weight: 800;
  color: var(--c-primary-dark, #1d4ed8);
}

.ce__big {
  margin: 0 0 10px;
  font-size: 19px;
  font-weight: 700;
  line-height: 1.65;
  color: var(--c-text, #0f172a);
}

.ce__follow {
  margin: 0 0 10px;
  font-size: 15.5px;
  line-height: 1.75;
  white-space: pre-wrap;
  color: var(--c-text, #0f172a);
}

.ce__mini-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ce__list {
  margin: 0;
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.ce__list li {
  font-size: var(--fs-body, 15px);
  line-height: 1.6;
  color: var(--c-text, #0f172a);
}

.ce__checks {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ce__checks li {
  display: flex;
  align-items: flex-start;
  gap: 4px;
}

/* 视觉框 20px，透明热区 40×40，与项目清单复选框同一方案 */
.ce__check {
  position: relative;
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  margin-top: -2px;
  padding: 0;
  font-size: 15px;
  font-weight: 800;
  color: #fff;
  background: transparent;
  border: 0;
  cursor: pointer;
}

.ce__check::before {
  content: '';
  position: absolute;
  left: 50%;
  top: 50%;
  width: 20px;
  height: 20px;
  transform: translate(-50%, -50%);
  border: 1.5px solid var(--c-border-strong, #94a3b8);
  border-radius: 6px;
  background: var(--c-surface, #fff);
}

.ce__check[aria-checked='true']::before {
  background: var(--c-primary-btn, #2563eb);
  border-color: var(--c-primary-btn, #2563eb);
}

.ce__check {
  z-index: 1;
  text-align: center;
  line-height: 40px;
}

.ce__checks li span {
  flex: 1 1 auto;
  padding-top: 7px;
  font-size: var(--fs-body, 15px);
  line-height: 1.6;
  color: var(--c-text, #0f172a);
}

.is-done {
  color: var(--c-text-sub, #94a3b8) !important;
  text-decoration: line-through;
}

.ce__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ce__chip {
  padding: 7px 13px;
  font-size: var(--fs-small, 14px);
  font-weight: 600;
  color: var(--c-primary-dark, #1d4ed8);
  background: rgba(37, 99, 235, 0.09);
  border-radius: var(--radius-pill, 999px);
}

.ce__phrases {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ce__phrase {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  width: 100%;
  min-height: 44px;
  padding: 12px 15px;
  font-family: inherit;
  text-align: left;
  background: var(--c-surface, #fff);
  border: 1.5px solid var(--c-border, #e2e8f0);
  border-left: 4px solid var(--c-primary-btn, #2563eb);
  border-radius: var(--radius-md, 12px);
  cursor: pointer;
  transition: transform 0.12s ease, border-color 0.15s ease, background 0.15s ease;
}

.ce__phrase:active {
  transform: scale(0.99);
  background: rgba(37, 99, 235, 0.05);
}

.ce__phrase-main {
  font-size: 16.5px;
  font-weight: 700;
  line-height: 1.55;
  color: var(--c-text, #0f172a);
}

.ce__phrase-sub {
  font-size: var(--fs-tiny, 12.5px);
  color: var(--c-text-sub, #64748b);
}

.ce__facts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 8px;
}

.ce__fact {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 10px 12px;
  background: var(--c-surface-sunken, #f8fafc);
  border: 1px solid var(--c-border, #e2e8f0);
  border-radius: var(--radius-md, 12px);
  min-width: 0;
}

.ce__fact span {
  font-size: var(--fs-tiny, 12.5px);
  color: var(--c-text-sub, #64748b);
}

.ce__fact strong {
  font-size: 15px;
  color: var(--c-text, #0f172a);
  word-break: break-all;
}

.ce__mono {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
}

.ce__empty {
  margin: 6px 0 0;
  font-size: var(--fs-small, 14px);
  color: var(--c-text-sub, #94a3b8);
}

@media (max-width: 767px) {
  .ce__step {
    font-size: 13px;
    padding: 6px 4px;
  }

  .ce__step-no {
    width: 18px;
    height: 18px;
    margin-right: 3px;
  }

  .ce__big {
    font-size: 18px;
  }
}
</style>
