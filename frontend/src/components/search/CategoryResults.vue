<script setup lang="ts">
// 搜索结果页 - 分类态（单源独立分页 + 结果筛选）：只负责展示，数据与动作由父组件注入
import WebResultCard from './WebResultCard.vue'
import PostResultCard from './PostResultCard.vue'
import UserResultCard from './UserResultCard.vue'
import PictureGrid from './PictureGrid.vue'
import GalleryGrid from '../gallery/GalleryGrid.vue'
import WorkGrid from '../work/WorkGrid.vue'
import ListState from './ListState.vue'
import ResultFilters from './ResultFilters.vue'
import { ref } from 'vue'
import type { RerankLevel, WebResult, Picture, SearchFilters, SearchSourceOption } from '../../api/search'
import type { GalleryCardItem } from '../../api/gallery'
import type { WorkItem } from '../../api/work'
import type { PostVO } from '../../api/post'
import type { UserVO } from '../../api/user'

const props = defineProps<{
  type: string
  /** 本页原始数据（判断是否有结果） */
  data: unknown[]
  /** 标题筛选后的展示数据 */
  displayData: unknown[]
  total: number
  page: number
  loading: boolean
  error: boolean
  title: string
  sources: string[]
  sourceOptions: SearchSourceOption[]
  filters: SearchFilters
  showSources: boolean
  showScriptFilters: boolean
  filterActive: boolean
  perPageOnly: boolean
  rerankLoading: boolean
  rerankApplied: boolean
  rerankDegraded: boolean
}>()

const emit = defineEmits<{
  (e: 'retry'): void
  (e: 'page-change', page: number): void
  (e: 'update:title', value: string): void
  (e: 'update:sources', value: string[]): void
  (e: 'update:filters', value: SearchFilters): void
  (e: 'reset'): void
  (e: 'rerank', level: RerankLevel): void
}>()

const deepAnalysis = ref(false)
</script>

<template>
  <ListState
    :loading="props.loading"
    :error="props.error"
    :empty="!props.loading && !props.error && props.data.length === 0"
    @retry="emit('retry')"
  />

  <!-- 结果页筛选：标题多关键字（前端）+ 来源（脚本源，服务端） -->
  <result-filters
    v-if="!props.loading && !props.error && (props.data.length > 0 || props.showSources)"
    :title="props.title"
    :sources="props.sources"
    :source-options="props.sourceOptions"
    :filters="props.filters"
    :show-sources="props.showSources"
    :show-script-filters="props.showScriptFilters"
    :active="props.filterActive"
    :result-count="props.displayData.length"
    :per-page-only="props.perPageOnly"
    @update:title="(v: string) => emit('update:title', v)"
    @update:sources="(v: string[]) => emit('update:sources', v)"
    @update:filters="(v: SearchFilters) => emit('update:filters', v)"
    @reset="emit('reset')"
  />

  <!-- 网页 AI 重排：用户主动点击，失败保留原顺序 -->
  <div
    v-if="props.type === 'web' && !props.loading && !props.error && props.data.length"
    class="nx-rerank-bar"
  >
    <button
      type="button"
      class="nx-rerank-btn"
      :class="{ 'is-loading': props.rerankLoading }"
      :disabled="props.rerankLoading"
      @click="emit('rerank', deepAnalysis ? 'CONTENT' : 'META')"
    >
      <span v-if="props.rerankLoading" class="nx-rerank-spinner" aria-hidden="true"></span>
      <span v-else class="nx-rerank-mark">✦</span>
      {{ props.rerankLoading ? 'AI 正在筛选…' : props.rerankApplied ? '重新 AI 重排' : 'AI 重排' }}
    </button>
    <label class="nx-rerank-deep">
      <input v-model="deepAnalysis" type="checkbox" :disabled="props.rerankLoading" />
      抓取正文深度分析
    </label>
    <span v-if="props.rerankApplied" class="nx-rerank-note">
      AI 相关性排序<template v-if="props.rerankDegraded">（部分降级）</template>
    </span>
  </div>

  <div v-if="!props.loading && props.displayData.length" class="nx-card-list nx-fade-up">
    <template v-if="props.type === 'web'">
      <web-result-card v-for="(item, i) in (props.displayData as WebResult[])" :key="i" :result="item" />
    </template>
    <template v-else-if="props.type === 'post'">
      <post-result-card v-for="item in (props.displayData as PostVO[])" :key="item.id" :post="item" />
    </template>
    <template v-else-if="props.type === 'user'">
      <user-result-card v-for="item in (props.displayData as UserVO[])" :key="item.id" :user="item" />
    </template>
    <template v-else-if="props.type === 'picture'">
      <picture-grid :pictures="props.displayData as Picture[]" />
    </template>
    <template v-else-if="props.type === 'illustration' || props.type === 'album'">
      <gallery-grid :items="props.displayData as GalleryCardItem[]" />
    </template>
    <template v-else-if="['novel', 'comic', 'anime', 'drama'].includes(props.type)">
      <work-grid :items="props.displayData as WorkItem[]" />
    </template>
  </div>

  <!-- 筛选后无结果 -->
  <a-empty
    v-if="!props.loading && !props.error && props.data.length > 0 && props.displayData.length === 0"
    description="当前页没有符合筛选的结果，试试放宽条件或翻页"
    class="nx-all-empty"
  />

  <!-- 分类态分页器 -->
  <div v-if="props.total > 0" class="nx-pagination">
    <a-pagination
      :current="props.page"
      :page-size="10"
      :total="Math.min(props.total, 10000)"
      @change="(page: number) => emit('page-change', page)"
    />
  </div>
</template>

<style scoped>
.nx-rerank-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 14px;
  margin: 18px 0 2px;
}
.nx-rerank-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  border: 1px solid var(--nx-ink);
  background: var(--nx-ink);
  color: var(--nx-surface);
  border-radius: var(--nx-radius-pill);
  padding: 7px 15px;
  font-family: var(--nx-font);
  font-size: 12px;
  letter-spacing: 0.04em;
  cursor: pointer;
  transition: transform 160ms var(--nx-ease), box-shadow 160ms var(--nx-ease),
    opacity 160ms ease;
}
.nx-rerank-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: var(--nx-shadow-hover);
}
.nx-rerank-btn:disabled {
  cursor: wait;
  opacity: 0.78;
}
.nx-rerank-mark {
  color: var(--nx-seal);
  animation: nx-rerank-pulse 1.8s ease-in-out infinite;
}
.nx-rerank-spinner {
  width: 12px;
  height: 12px;
  border: 2px solid currentColor;
  border-right-color: transparent;
  border-radius: 50%;
  animation: nx-rerank-spin 700ms linear infinite;
}
.nx-rerank-deep {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--nx-ink-2);
  font-size: 12px;
  cursor: pointer;
  user-select: none;
}
.nx-rerank-deep input {
  accent-color: var(--nx-ink);
}
.nx-rerank-note {
  color: var(--nx-ink-3);
  font-size: 11px;
  letter-spacing: 0.03em;
}
.nx-card-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 12px;
}
@keyframes nx-rerank-spin {
  to { transform: rotate(360deg); }
}
@keyframes nx-rerank-pulse {
  0%, 100% { opacity: 0.55; transform: scale(0.92); }
  50% { opacity: 1; transform: scale(1.08); }
}
.nx-pagination {
  display: flex;
  justify-content: center;
  margin-top: 24px;
}
.nx-all-empty {
  margin-top: 64px;
}
</style>
