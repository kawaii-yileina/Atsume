<script setup lang="ts">
// 搜索结果页 - 分类态（单源独立分页 + 结果筛选）：只负责展示，数据与动作由父组件注入
import WebResultCard from './WebResultCard.vue'
import PostResultCard from './PostResultCard.vue'
import UserResultCard from './UserResultCard.vue'
import PictureGrid from './PictureGrid.vue'
import GalleryGrid from '../gallery/GalleryGrid.vue'
import ListState from './ListState.vue'
import ResultFilters from './ResultFilters.vue'
import type { WebResult, Picture, SearchSourceOption } from '../../api/search'
import type { GalleryCardItem } from '../../api/gallery'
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
  showSources: boolean
  filterActive: boolean
  perPageOnly: boolean
}>()

const emit = defineEmits<{
  (e: 'retry'): void
  (e: 'page-change', page: number): void
  (e: 'update:title', value: string): void
  (e: 'update:sources', value: string[]): void
  (e: 'reset'): void
}>()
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
    :show-sources="props.showSources"
    :active="props.filterActive"
    :result-count="props.displayData.length"
    :per-page-only="props.perPageOnly"
    @update:title="(v: string) => emit('update:title', v)"
    @update:sources="(v: string[]) => emit('update:sources', v)"
    @reset="emit('reset')"
  />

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
.nx-card-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 12px;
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
