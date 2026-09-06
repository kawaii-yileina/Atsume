<script setup lang="ts">
// 来源 Tab：选中渐变下划线 + 结果数量徽标（PRD §9.5）
import { computed } from 'vue'

export interface SourceTab {
  value: string
  label: string
  icon: string
  count?: number
}

const props = defineProps<{
  tabs: SourceTab[]
  active: string
}>()

const emit = defineEmits<{
  (e: 'change', value: string): void
}>()

const activeValue = computed(() => props.active)
</script>

<template>
  <div class="nx-tabs" role="tablist">
    <button
      v-for="tab in props.tabs"
      :key="tab.value"
      type="button"
      role="tab"
      class="nx-tab"
      :class="{ 'nx-tab--active': tab.value === activeValue }"
      :aria-selected="tab.value === activeValue"
      @click="emit('change', tab.value)"
    >
      <span class="nx-tab-icon">{{ tab.icon }}</span>
      {{ tab.label }}
      <span v-if="tab.count !== undefined" class="nx-tab-badge">{{ tab.count }}</span>
    </button>
  </div>
</template>

<style scoped>
.nx-tabs {
  display: flex;
  gap: 4px;
  border-bottom: 1px solid rgba(28, 32, 68, 0.08);
}
.nx-tab {
  position: relative;
  border: none;
  background: none;
  padding: 10px 16px;
  font-size: 14px;
  color: var(--nx-text-2);
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: color 150ms ease;
}
.nx-tab:hover {
  color: var(--nx-text-1);
}
.nx-tab--active {
  color: var(--nx-primary);
  font-weight: 600;
}
/* 渐变下划线 */
.nx-tab--active::after {
  content: '';
  position: absolute;
  left: 12px;
  right: 12px;
  bottom: -1px;
  height: 2px;
  border-radius: 2px;
  background: var(--nx-gradient);
}
.nx-tab-badge {
  background: rgba(79, 107, 255, 0.1);
  color: var(--nx-primary);
  border-radius: 10px;
  font-size: 12px;
  padding: 0 8px;
  line-height: 18px;
}
</style>
