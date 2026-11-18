<script setup lang="ts">
// 结果页筛选条（PRD §10.3 + A4.1 §9.7）：
// - 标题多关键字（前端 AND，仅作用于当前页）
// - 来源多选（脚本源，服务端筛选，分页总数同步收敛）
// - 统一筛选（脚本源，服务端透传到 opts.filters：标签/分级/尺寸/作者/时间/排序）
// 状态由父组件经 URL query 持有，本组件只做展示与事件上抛
import { computed, ref, watch } from 'vue'
import type { SearchFilters, SearchSourceOption } from '../../api/search'

const props = defineProps<{
  title: string
  sources: string[]
  sourceOptions: SearchSourceOption[]
  filters: SearchFilters
  /** 是否展示来源筛选（仅脚本源有来源概念） */
  showSources: boolean
  /** 是否展示统一筛选（仅脚本源支持） */
  showScriptFilters: boolean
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
  (e: 'update:filters', value: SearchFilters): void
  (e: 'reset'): void
}>()

const advancedOpen = ref(false)
const tagsIncludeText = ref((props.filters.tagsInclude ?? []).join(' '))
const tagsExcludeText = ref((props.filters.tagsExclude ?? []).join(' '))
const authorText = ref(props.filters.author ?? '')

watch(
  () => props.filters.tagsInclude,
  (value) => {
    tagsIncludeText.value = (value ?? []).join(' ')
  },
)
watch(
  () => props.filters.tagsExclude,
  (value) => {
    tagsExcludeText.value = (value ?? []).join(' ')
  },
)
watch(
  () => props.filters.author,
  (value) => {
    authorText.value = value ?? ''
  },
)

function splitTerms(value: string): string[] {
  return value.split(/[\s,，、;；|+/]+/).map((item) => item.trim()).filter(Boolean)
}

function commitTags() {
  const next: SearchFilters = { ...props.filters }
  applyFilter(next, 'tagsInclude', splitTerms(tagsIncludeText.value))
  applyFilter(next, 'tagsExclude', splitTerms(tagsExcludeText.value))
  emitIfChanged(next)
}

function commitAuthor() {
  patch('author', authorText.value.trim() || undefined)
}

function patch<K extends keyof SearchFilters>(key: K, value: SearchFilters[K] | undefined) {
  const next: SearchFilters = { ...props.filters }
  applyFilter(next, key, value)
  emitIfChanged(next)
}

function emitIfChanged(next: SearchFilters) {
  if (JSON.stringify(next) === JSON.stringify(props.filters)) return
  emit('update:filters', next)
}

function applyFilter<K extends keyof SearchFilters>(
  target: SearchFilters,
  key: K,
  value: SearchFilters[K] | undefined,
) {
  const empty =
    value === undefined ||
    value === null ||
    value === '' ||
    (Array.isArray(value) && value.length === 0)
  if (empty) {
    delete target[key]
  } else {
    target[key] = value
  }
}

function onSourceChange(value: unknown) {
  emit('update:sources', Array.isArray(value) ? (value as string[]) : [])
}

const activeAdvancedCount = computed(() => {
  const filters = props.filters
  let count = 0
  if (filters.tagsInclude?.length) count++
  if (filters.tagsExclude?.length) count++
  if (filters.rating) count++
  if (filters.minWidth) count++
  if (filters.minHeight) count++
  if (filters.mediaType) count++
  if (filters.author) count++
  if (filters.dateFrom || filters.dateTo) count++
  if (filters.sort) count++
  return count
})
</script>

<template>
  <div class="nx-filters">
    <a-input
      :value="props.title"
      class="nx-filter-title"
      placeholder="标题再筛选（空格分隔多关键字，需全部命中）"
      allow-clear
      @update:value="(v: string) => emit('update:title', v)"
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
    <button
      v-if="props.showScriptFilters"
      type="button"
      class="nx-filter-advanced"
      :class="{ 'nx-filter-advanced--open': advancedOpen }"
      @click="advancedOpen = !advancedOpen"
    >
      高级筛选<template v-if="activeAdvancedCount"> · {{ activeAdvancedCount }}</template>
    </button>
    <button v-if="props.active" class="nx-filter-reset" type="button" @click="emit('reset')">
      重置
    </button>
  </div>

  <div v-if="props.showScriptFilters && advancedOpen" class="nx-filter-panel">
    <label class="nx-filter-field">
      <span>包含标签</span>
      <a-input
        v-model:value="tagsIncludeText"
        placeholder="空格分隔，需全部命中；回车应用"
        allow-clear
        @press-enter="commitTags"
        @blur="commitTags"
      />
    </label>
    <label class="nx-filter-field">
      <span>排除标签</span>
      <a-input
        v-model:value="tagsExcludeText"
        placeholder="空格分隔，命中则排除；回车应用"
        allow-clear
        @press-enter="commitTags"
        @blur="commitTags"
      />
    </label>
    <label class="nx-filter-field">
      <span>作者</span>
      <a-input
        v-model:value="authorText"
        placeholder="画师 / coser；回车应用"
        allow-clear
        @press-enter="commitAuthor"
        @blur="commitAuthor"
      />
    </label>
    <label class="nx-filter-field">
      <span>分级</span>
      <a-select
        :value="props.filters.rating"
        placeholder="不限"
        allow-clear
        :options="[
          { label: 'Safe', value: 'safe' },
          { label: 'Questionable', value: 'questionable' },
          { label: 'Explicit', value: 'explicit' },
        ]"
        @change="(v: unknown) => patch('rating', (v as string) || undefined)"
      />
    </label>
    <label class="nx-filter-field">
      <span>媒体类型</span>
      <a-select
        :value="props.filters.mediaType"
        placeholder="不限"
        allow-clear
        :options="[
          { label: '图片', value: 'image' },
          { label: '视频', value: 'video' },
          { label: '图集', value: 'gallery' },
        ]"
        @change="(v: unknown) => patch('mediaType', (v as string) || undefined)"
      />
    </label>
    <label class="nx-filter-field">
      <span>最小宽度</span>
      <a-input-number
        :value="props.filters.minWidth"
        :min="1"
        :max="20000"
        placeholder="px"
        @change="(v: number | null) => patch('minWidth', v ?? undefined)"
      />
    </label>
    <label class="nx-filter-field">
      <span>最小高度</span>
      <a-input-number
        :value="props.filters.minHeight"
        :min="1"
        :max="20000"
        placeholder="px"
        @change="(v: number | null) => patch('minHeight', v ?? undefined)"
      />
    </label>
    <label class="nx-filter-field">
      <span>起始日期</span>
      <input
        type="date"
        class="nx-filter-native"
        :value="props.filters.dateFrom || ''"
        @change="patch('dateFrom', ($event.target as HTMLInputElement).value || undefined)"
      />
    </label>
    <label class="nx-filter-field">
      <span>结束日期</span>
      <input
        type="date"
        class="nx-filter-native"
        :value="props.filters.dateTo || ''"
        @change="patch('dateTo', ($event.target as HTMLInputElement).value || undefined)"
      />
    </label>
    <label class="nx-filter-field">
      <span>排序</span>
      <a-select
        :value="props.filters.sort"
        placeholder="源站默认"
        allow-clear
        :options="[
          { label: '最新', value: 'newest' },
          { label: '最早', value: 'oldest' },
          { label: '热门', value: 'popular' },
          { label: '相关度', value: 'relevance' },
        ]"
        @change="(v: unknown) => patch('sort', (v as string) || undefined)"
      />
    </label>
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
.nx-filter-panel {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  gap: 12px;
  margin: 12px 0 4px;
  padding: 14px;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: var(--nx-surface);
}
.nx-filter-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12px;
  color: var(--nx-ink-2);
}
.nx-filter-native {
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--nx-rule-strong);
  border-radius: var(--nx-radius-sm);
  background: var(--nx-paper);
  color: var(--nx-ink);
  font: inherit;
}
.nx-filter-advanced,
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
.nx-filter-advanced--open,
.nx-filter-advanced:hover,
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
