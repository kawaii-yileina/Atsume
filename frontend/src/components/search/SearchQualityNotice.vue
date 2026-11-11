<script setup lang="ts">
// 搜索质量提示（A4.2）：把后端过滤掉的重复/死链数量与被降级来源如实告知用户
import { computed } from 'vue'
import type { SearchQuality } from '../../api/search'

const props = defineProps<{ quality?: SearchQuality | null }>()

const visible = computed(() => {
  const quality = props.quality
  return !!quality && (quality.duplicateRemoved > 0 || quality.deadLinkRemoved > 0
    || quality.degradedSources.length > 0)
})

const summary = computed(() => {
  const quality = props.quality
  if (!quality) return ''
  const parts: string[] = []
  if (quality.duplicateRemoved > 0) parts.push(`合并重复 ${quality.duplicateRemoved} 条`)
  if (quality.deadLinkRemoved > 0) parts.push(`过滤失效 ${quality.deadLinkRemoved} 条`)
  return parts.join(' · ')
})
</script>

<template>
  <div v-if="visible" class="nx-quality">
    <span v-if="summary" class="nx-num nx-quality-summary">{{ summary }}</span>
    <span v-for="source in props.quality?.degradedSources ?? []" :key="source.name" class="nx-quality-source">
      「{{ source.displayName }}」暂时不可用（连续失败 {{ source.failureCount }} 次，健康分 {{ source.score }}）
    </span>
  </div>
</template>

<style scoped>
.nx-quality {
  margin-top: 16px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
  padding: 8px 12px;
  border: 1px dashed var(--nx-rule);
  border-radius: var(--nx-radius-sm);
  background: var(--nx-surface);
  font-size: 12px;
  color: var(--nx-ink-3);
}
.nx-quality-summary {
  color: var(--nx-ink-2);
}
.nx-quality-source {
  color: var(--nx-seal);
}
</style>
