<script setup lang="ts">
// 来源书脊（PLATE）：竖排目录，编号 + 名称 + 命中数；当前项以印章红标记
// 窄屏自动转为横排换行
export interface SourceTab {
  value: string
  label: string
  icon: string
  /** 目录编号（如 01），与首页来源编号一致 */
  no?: string
  count?: number
}

const props = defineProps<{
  tabs: SourceTab[]
  active: string
}>()

const emit = defineEmits<{
  (e: 'change', value: string): void
}>()
</script>

<template>
  <div class="nx-spine" role="tablist" aria-label="来源筛选">
    <p class="nx-eyebrow nx-spine-title">来源 · Sources</p>
    <button
      v-for="tab in props.tabs"
      :key="tab.value"
      type="button"
      role="tab"
      class="nx-spine-item"
      :class="{ 'nx-spine-item--active': tab.value === props.active }"
      :aria-selected="tab.value === props.active"
      @click="emit('change', tab.value)"
    >
      <span class="nx-spine-no nx-num">{{ tab.no || '—' }}</span>
      <span class="nx-spine-label">{{ tab.label }}</span>
      <span v-if="tab.count !== undefined" class="nx-spine-count nx-num">{{ tab.count }}</span>
    </button>
  </div>
</template>

<style scoped>
.nx-spine {
  position: sticky;
  top: 78px;
  display: flex;
  flex-direction: column;
}
.nx-spine-title {
  margin: 0 0 8px;
}
.nx-spine-item {
  display: flex;
  align-items: baseline;
  gap: 10px;
  border: none;
  border-left: 2px solid transparent;
  border-bottom: 1px solid var(--nx-rule);
  border-radius: 0 var(--nx-radius-sm) var(--nx-radius-sm) 0;
  background: none;
  padding: 9px 8px 9px 10px;
  cursor: pointer;
  text-align: left;
  font-family: var(--nx-font);
  font-size: 14px;
  color: var(--nx-ink-2);
  transition: color 120ms ease, border-color 120ms ease, background 180ms var(--nx-ease);
}
.nx-spine-item:hover {
  color: var(--nx-ink);
  background: var(--nx-surface);
}
.nx-spine-no {
  width: 18px;
  flex-shrink: 0;
  font-size: 11px;
  color: var(--nx-ink-3);
}
.nx-spine-label {
  flex: 1;
}
.nx-spine-count {
  font-size: 12px;
  color: var(--nx-ink-3);
}
.nx-spine-item--active {
  border-left-color: var(--nx-seal);
  color: var(--nx-seal);
}
.nx-spine-item--active .nx-spine-no {
  color: var(--nx-seal);
}
.nx-spine-item--active .nx-spine-label {
  font-weight: 600;
}

@media (max-width: 860px) {
  .nx-spine {
    position: static;
    flex-direction: row;
    flex-wrap: wrap;
    gap: 0 16px;
    border-bottom: 1px solid var(--nx-ink);
    padding-bottom: 4px;
  }
  .nx-spine-title {
    width: 100%;
  }
  .nx-spine-item {
    border-bottom: none;
    padding-left: 0;
  }
}
</style>
