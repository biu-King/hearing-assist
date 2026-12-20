<template>
  <div class="share">
    <p class="share__lead">
      把这次沟通的要点做成一张图，可以直接发微信给家人，复诊时也能拿给医生看。
    </p>

    <div class="share__acts">
      <button
        class="btn btn--main btn--small"
        type="button"
        :disabled="loading || !conversationId"
        @click="generate"
      >
        {{ loading ? '生成中…' : (dataUrl ? '重新生成' : '生成分享卡') }}
      </button>
      <a v-if="dataUrl" class="btn btn--ghost btn--small" :href="dataUrl" :download="fileName">
        保存图片
      </a>
      <!-- F10 一页纪要导出：把同一份要点文本存为 .txt，方便粘贴到微信或文档里 -->
      <button v-if="cardText" class="btn btn--ghost btn--small" type="button" @click="downloadText">
        导出文本
      </button>
    </div>

    <p v-if="hint" class="share__hint">{{ hint }}</p>

    <div v-if="dataUrl" class="share__preview">
      <img :src="dataUrl" alt="沟通要点分享卡预览" />
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { fetchShareCard } from '../api/extension.js'

const props = defineProps({
  /** 当前会话 ID；没有会话时不生成 */
  conversationId: { type: Number, default: null }
})

const loading = ref(false)
/** 生成后的图片 dataURL，直接给 img 和下载链接复用 */
const dataUrl = ref('')
/** 后端返回的要点文本，用于导出 .txt */
const cardText = ref('')
/** 一行状态提示：只在需要注意时出现 */
const hint = ref('')

/** 文件名带日期，同一份报告多次导出不会互相覆盖 */
const fileName = (() => {
  const d = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `沟通要点-${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}.png`
})()

/** 导出文本：本机生成 Blob，不上传服务器 */
function downloadText () {
  if (!cardText.value) return
  const blob = new Blob([cardText.value], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = fileName.replace(/\.png$/, '.txt')
  a.click()
  URL.revokeObjectURL(url)
}

/**
 * 生成分享卡：后端出文本、这里用 canvas 画图。
 *
 * 不上传图片、不引第三方库：图片全程留在浏览器里，
 * 沟通内容（可能含病情与个人信息）不会因为「分享」多经过一次服务器。
 */
async function generate () {
  if (!props.conversationId || loading.value) return
  loading.value = true
  hint.value = ''
  try {
    const data = await fetchShareCard(props.conversationId)
    const text = (data && data.text) || ''
    if (!text.trim()) {
      hint.value = '这次沟通还没有内容可分享，先录一轮再试。'
      return
    }
    cardText.value = text
    dataUrl.value = drawCard(text)
  } catch (e) {
    hint.value = e.message || '生成失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

/** 画布逻辑宽度（CSS 像素）；导出时按 2 倍缩放，手机上放大也清楚 */
const W = 720
const PAD = 40
/** 正文可用宽度 */
const TEXT_W = W - PAD * 2

/**
 * 把纯文本画成一张竖版长图。
 * @param {string} text 后端返回的要点文本
 * @returns {string} PNG 的 dataURL
 */
function drawCard (text) {
  // 先排好版再决定画布高度：文本长度不定，硬编码高度会把长会话截断
  const measure = document.createElement('canvas').getContext('2d')
  const blocks = layout(measure, text)
  const height = blocks.reduce((sum, b) => sum + b.height, 0) + PAD * 2

  const canvas = document.createElement('canvas')
  const scale = 2
  canvas.width = W * scale
  canvas.height = height * scale
  const ctx = canvas.getContext('2d')
  ctx.scale(scale, scale)

  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, W, height)

  // 顶部品牌条：让收到图的人知道这张卡从哪来
  ctx.fillStyle = '#1e64ff'
  ctx.fillRect(0, 0, W, 6)

  let y = PAD
  blocks.forEach((b) => {
    if (b.lines.length) {
      ctx.font = b.font
      ctx.fillStyle = b.color
      ctx.textBaseline = 'top'
      b.lines.forEach((line) => {
        ctx.fillText(line, PAD, y)
        y += b.lineHeight
      })
    }
    y += b.gap
  })

  return canvas.toDataURL('image/png')
}

/**
 * 逐行排版：标题行、小节标题、正文分别用不同字号与颜色。
 *
 * 后端返回的文本是「■ 小节标题」开头的行式结构，
 * 这里按前缀识别小节标题，其余行按宽度自动折行。
 */
function layout (ctx, text) {
  const blocks = []
  const lines = text.split('\n')

  lines.forEach((raw, idx) => {
    const line = raw.trimEnd()
    if (!line.trim()) {
      blocks.push(blank(10))
      return
    }
    const isTitle = idx === 0
    const isSection = line.startsWith('■')
    const isMeta = idx === 1 || idx === 2 // 时间 / 轮次
    const font = isTitle
      ? '700 30px "Microsoft YaHei", "PingFang SC", sans-serif'
      : isSection
        ? '700 22px "Microsoft YaHei", "PingFang SC", sans-serif'
        : '400 21px "Microsoft YaHei", "PingFang SC", sans-serif'
    const lineHeight = isTitle ? 42 : isSection ? 32 : 32
    const color = isTitle ? '#1f2329' : isSection ? '#1e64ff' : isMeta ? '#5c6570' : '#1f2329'

    blocks.push({
      font,
      color,
      lineHeight,
      lines: wrap(ctx, line, font, TEXT_W),
      height: 0,
      gap: isTitle ? 10 : isSection ? 6 : 4
    })
  })

  // 高度回填：blocks 先排好后才能按行数算出每块占多高
  blocks.forEach((b) => {
    if (b.blank) return
    b.height = b.lines.length * b.lineHeight + b.gap
  })
  return blocks
}

/** 空行块：只占高度，不画内容 */
function blank (h) {
  return { lines: [], lineHeight: h, height: h, gap: h, font: '', color: '#000', blank: true }
}

/**
 * 按可用宽度折行。
 * 中文没有词间空格，逐字累加即可；遇到英文/数字也不需要特殊处理，
 * 因为本卡是给人读的摘要，不是排版稿，断在任意字符处都不影响理解。
 */
function wrap (ctx, text, font, maxWidth) {
  ctx.font = font
  const result = []
  let current = ''
  for (const ch of text) {
    const next = current + ch
    if (ctx.measureText(next).width > maxWidth && current) {
      result.push(current)
      current = ch
    } else {
      current = next
    }
  }
  if (current) result.push(current)
  return result
}
</script>

<style scoped lang="scss">
.share {
  display: flex;
  flex-direction: column;
  gap: 12px;

  &__lead {
    font-size: var(--fs-body);
    line-height: 1.6;
    color: var(--c-text-sub);
  }

  &__acts {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
  }

  &__hint {
    font-size: var(--fs-tiny);
    color: var(--c-warn);
    line-height: 1.6;
  }

  &__preview {
    margin-top: 4px;
    border: 1px solid var(--c-border);
    border-radius: var(--radius-lg);
    overflow: hidden;
    background-color: var(--c-surface-sunken);

    img {
      display: block;
      width: 100%;
      height: auto;
    }
  }
}
</style>
