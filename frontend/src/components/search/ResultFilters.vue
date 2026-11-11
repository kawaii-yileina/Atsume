<script setup lang="ts">
// 结果页筛选条（PRD §10.3）：
// - 标题多关键字（前端 AND，仅作用于当前页）
// - 来源多选（脚本源，服务端筛选，分页总数同步收敛）
// 状态由父组件经 URL query 持有，本组件只做展示与事件上抛
import type { SearchSourceOption } from '../../api/search'

const props = defineProps<{
  title: string
  sources: string[]
  sourceOptions: SearchSourceOption[]
  /** 是否展示来源筛选（仅脚本源有来源概念） */
  showSources: boolean
  /** 是否已有生效筛选（决定是否展示重置与计数） */
  active: boolean
  /** 筛选后条数 */
  resultCount: number
  /** 标题筛选仅作用于当前页时提示 */
  perPageOnly: boolean
}>()

const emit = defineEmits<{
  (e: 'update:title', value: string): void
  (e: 'update:sources', value: string[]): void
  (e: 'reset'): void
}>()

function onTitleInput(value: string) {
  emit('update:title', value)
}

function onSourceChange(value: unknown) {
  emit('update:sources', Array.isArray(value) ? (value as string[]) : [])
}
</script>

<template>
  <div class="nx-filters">
    <a-input
      :value="props.title"
      class="nx-filter-title"
      placeholder="标题再筛选（空格分隔多关键字，需全部命中）"
      allow-clear
      @update:value="onTitleInput"
    />
    <a-select
      v-if="props.showSources"
      :value="props.sources"
      class="nx-filter-source"
      mode="multiple"
      :options="props.sourceOptions.map((s) => ({ label: s.displayName, value: s.name }))"
      placeholder="按来源筛选"
      :max-tag-count="2"
      allow-clear
      @change="onSourceChange"
    />
    <button v-if="props.active" class="nx-filter-reset" type="button" @click="emit('reset')">
      重置
    </button>
  </div>
  <p v-if="props.active" class="nx-filter-hint nx-num">
    筛选后 {{ props.resultCount }} 条<template v-if="props.perPageOnly">（仅当前页）</template>
  </p>
</template>

<style scoped>
.nx-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin: 18px 0 4px;
}
.nx-filter-title {
  flex: 1 1 260px;
  min-width: 220px;
}
.nx-filter-source {
  flex: 0 1 300px;
  min-width: 200px;
}
.nx-filter-reset {
  border: 1px solid var(--nx-rule-strong);
  background: none;
  border-radius: var(--nx-radius-pill);
  padding: 4px 14px;
  font-size: 12px;
  color: var(--nx-ink-2);
  cursor: pointer;
  transition: color 120ms ease, border-color 120ms ease;
}
.nx-filter-reset:hover {
  color: var(--nx-seal);
  border-color: var(--nx-seal);
}
.nx-filter-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--nx-ink-3);
}
</style>
