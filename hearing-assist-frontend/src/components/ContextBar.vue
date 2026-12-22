<template>
  <section class="ctx" aria-label="沟通场景与识别语种设置">
    <div class="ctx__group">
      <span class="ctx__label" id="scene-label">当前场景</span>
      <div class="ctx__chips" role="group" aria-labelledby="scene-label">
        <button
          v-for="s in scenes"
          :key="s.key"
          class="ctx__chip"
          :class="{ 'ctx__chip--active': modelValue.scene === s.key }"
          type="button"
          :aria-pressed="modelValue.scene === s.key"
          :aria-label="s.aria || s.label"
          :title="s.aria || s.label"
          @click="update('scene', s.key)"
        >
          <svg
            class="ctx__icon"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
            focusable="false"
          >
            <path v-for="(d, i) in s.paths" :key="`p${i}`" :d="d" />
            <circle
              v-for="(c, i) in (s.circles || [])"
              :key="`c${i}`"
              :cx="c.cx"
              :cy="c.cy"
              :r="c.r"
            />
          </svg>
          {{ s.label }}
        </button>
      </div>
    </div>

    <div class="ctx__group">
      <label class="ctx__label" for="lang-select">对方说的语言</label>
      <select
        id="lang-select"
        class="ctx__select"
        :value="modelValue.language"
        @change="update('language', $event.target.value)"
      >
        <option v-for="l in languages" :key="l.key" :value="l.key">{{ l.label }}</option>
      </select>
    </div>

    <div class="ctx__group">
      <label class="ctx__label" for="pickup-select">手机放哪</label>
      <select
        id="pickup-select"
        class="ctx__select"
        :value="modelValue.pickup || 'near'"
        @change="update('pickup', $event.target.value)"
      >
        <option v-for="p in pickups" :key="p.key" :value="p.key">{{ p.label }}</option>
      </select>
    </div>

    <p class="ctx__hint">
      选好场景后，常用语与要点卡片会按场景优先展示；方言识别效果因环境而异，请以实际为准。
      <template v-if="modelValue.pickup === 'far'">
        对方隔着桌面说话时选「放在桌上」，识别更稳；目前该模式仅普通话可用。
      </template>
    </p>
  </section>
</template>

<script setup>
/**
 * 场景与语种选择条（M1 场景化 + M4 多方言）。
 * 场景决定常用语与词库预设；语种透传给语音识别服务。
 *
 * 这里只放用户真正要选的两件事。供应商名称、模型标识、服务可用性
 * 属于技术实现细节，统一收敛到「使用声明」里披露，不在主界面呈现——
 * 与现实网站一致：用户看到的是功能，不是背后的技术栈。
 */
const props = defineProps({
  modelValue: {
    type: Object,
    default: () => ({ scene: 'daily', language: 'MANDARIN', pickup: 'near' })
  }
})
const emit = defineEmits(['update:modelValue'])

function update (key, value) {
  emit('update:modelValue', { ...props.modelValue, [key]: value })
}

/* 图标统一为 24×24 线性 SVG（stroke=currentColor，随选中态反白），
   不再使用在不同手机字体里字形不一致的 ＋/¥/↗/▤/◡ 字符。 */
const scenes = [
  {
    key: 'medical',
    label: '就医',
    aria: '就医问诊',
    paths: [
      'M4 4.5h16A1.5 1.5 0 0 1 21.5 6v12a1.5 1.5 0 0 1-1.5 1.5H4A1.5 1.5 0 0 1 2.5 18V6A1.5 1.5 0 0 1 4 4.5z',
      'M12 8.4v7.2M8.4 12h7.2'
    ]
  },
  {
    key: 'bank',
    label: '银行',
    aria: '银行金融',
    paths: [
      'M9 8.2l3 3.5 3-3.5',
      'M12 11.7V17.2',
      'M9.3 14h5.4',
      'M9.3 16.3h5.4'
    ],
    circles: [{ cx: 12, cy: 12, r: 8.6 }]
  },
  {
    key: 'shopping',
    label: '购物',
    aria: '购物消费',
    paths: [
      'M5.8 8.2h12.4l-.9 11.1a1.6 1.6 0 0 1-1.6 1.5H8.3a1.6 1.6 0 0 1-1.6-1.5z',
      'M9 8.2V6.7a3 3 0 0 1 6 0v1.5'
    ]
  },
  {
    key: 'delivery',
    label: '快递',
    aria: '快递外卖',
    paths: [
      'M12 3.4 20.2 7.5v9L12 20.6 3.8 16.5v-9z',
      'M3.8 7.5 12 11.6l8.2-4.1',
      'M12 11.6v9',
      'M7.9 5.5l8.2 4.1'
    ]
  },
  {
    key: 'transport',
    label: '出行',
    aria: '出行乘车',
    paths: [
      'M6 3.6h12a2 2 0 0 1 2 2v8.9a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5.6a2 2 0 0 1 2-2z',
      'M4 10h16',
      'M6.8 6.8h4.4'
    ],
    circles: [
      { cx: 8, cy: 16.9, r: 1.7 },
      { cx: 16, cy: 16.9, r: 1.7 }
    ]
  },
  {
    key: 'government',
    label: '办事',
    aria: '政务办事',
    paths: [
      'M3.5 9.8 12 4l8.5 5.8',
      'M5.6 10v7.4M9.9 10v7.4M14.1 10v7.4M18.4 10v7.4',
      'M6 17.4h12',
      'M4 19.8h16'
    ]
  },
  {
    key: 'daily',
    label: '日常',
    aria: '日常生活',
    paths: [
      'M4 10.8 12 4.5l8 6.3',
      'M6.2 9.6V19.5h11.6V9.6',
      'M10.2 19.5v-4.6h3.6v4.6'
    ]
  }
]

const languages = [
  { key: 'MANDARIN', label: '普通话' },
  { key: 'CANTONESE', label: '粤语' },
  { key: 'SICHUAN', label: '四川话' },
  { key: 'ENGLISH', label: '英语' }
]

/**
 * 拾音方式：手机贴着嘴边还是放在桌上。
 *
 * 这是设备姿态，不是语言——对方隔着柜台说话时，贴着手机的模型会明显掉字，
 * 所以给用户一个「手机放哪」的选择，而不是让他们在听不懂的术语里挑。
 */
const pickups = [
  { key: 'near', label: '贴近说话' },
  { key: 'far', label: '放在桌上' }
]
</script>

<style scoped lang="scss">
.ctx {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px 26px;
  padding: 14px 0 16px;
  background: transparent;
  border: 0;
  border-bottom: 1px solid var(--c-border);
}

.ctx__group {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.ctx__label {
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--c-text-sub);
  white-space: nowrap;
}

/* ============================================================
   场景选择：编辑式下划线标签，取代一排药丸
   选中项用朱砂下划线 + 加粗文字表达，不靠填充色块
   ============================================================ */
.ctx__chips {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

/* 场景胶囊：选中项实心蓝底白字。
   原来是下划线标签，选中与否只差一条 2px 线，
   在嘈杂环境里（这个工具的主战场）几乎看不出选的是哪个场景。
   实心蓝底 + 白字对比度 7:1，一眼可辨。 */
.ctx__chip {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 38px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--c-text-sub);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-pill);
  cursor: pointer;
  transition: color var(--dur) var(--ease), background-color var(--dur) var(--ease),
    border-color var(--dur) var(--ease), transform var(--dur) var(--ease);

  &:hover {
    color: var(--c-primary-dark);
    background-color: var(--c-primary-soft);
    border-color: #c2d8ff;
  }

  &:active {
    transform: scale(0.97);
  }

  &--active {
    color: #ffffff;
    font-weight: 700;
    background-color: var(--c-primary-btn);
    border-color: var(--c-primary-dark);
  }

  &--active:hover {
    color: #ffffff;
    background-color: var(--c-primary-dark);
    border-color: var(--c-primary-dark);
  }
}

.ctx__icon {
  width: 16px;
  height: 16px;
  flex: none;
  opacity: 0.92;
}

.ctx__select {
  min-height: 38px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius);
  cursor: pointer;
  transition: border-color var(--dur) var(--ease), box-shadow var(--dur) var(--ease);

  &:hover {
    border-color: var(--c-border-strong);
  }

  &:focus-visible {
    border-color: var(--c-primary);
  }
}

.ctx__hint {
  flex: 1 1 100%;
  margin: 0;
  font-size: var(--fs-small);
  line-height: 1.7;
  color: var(--c-text-sub);
}

/* V4.6 手机端：场景胶囊与语种/拾音下拉是首屏最高频控件，
   触控高度从 38 提到 42，拇指点选更稳；视觉密度基本不变。 */
@media (max-width: 767px) {
  .ctx__chip {
    min-height: 42px;
    padding: 0 14px;
  }

  .ctx__select {
    min-height: 42px;
  }
}
</style>
