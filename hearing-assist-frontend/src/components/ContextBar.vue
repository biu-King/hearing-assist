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
          @click="update('scene', s.key)"
        >
          <span class="ctx__icon" aria-hidden="true">{{ s.icon }}</span>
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

const scenes = [
  { key: 'medical', label: '就医', icon: '＋' },
  { key: 'shopping', label: '购物', icon: '¥' },
  { key: 'transport', label: '出行', icon: '↗' },
  { key: 'government', label: '办事', icon: '▤' },
  { key: 'daily', label: '日常', icon: '◡' }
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
  font-size: var(--fs-small);
  opacity: 0.85;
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

</style>
