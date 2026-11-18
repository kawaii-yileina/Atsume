<script setup lang="ts">
// 搜索结果页（PRD §10.3）：
// - URL query（q/type/page/sources/title）为唯一状态源，刷新/前进后退/复制链接均可还原
// - 全部态：分区展示四源前 N 条；分类态：该源独立分页 + 结果筛选
// - PLATE 布局：左"来源书脊" + 右目录条目，编号即来源
// - 状态与数据加载抽到 useSearchResults，视图只做展示编排
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import SourceTabs from '../components/search/SourceTabs.vue'
import AggregateResults from '../components/search/AggregateResults.vue'
import CategoryResults from '../components/search/CategoryResults.vue'
import SearchAside from '../components/search/SearchAside.vue'
import SearchQualityNotice from '../components/search/SearchQualityNotice.vue'
import CaptchaChallengeModal from '../components/search/CaptchaChallengeModal.vue'
import { useSearchResults } from '../composables/useSearchResults'
import { pushSearchState } from '../composables/useSearchState'

const router = useRouter()

const {
  state,
  aggregate,
  TABS,
  tabsWithCount,
  aggregateVO,
  aggregateLoading,
  aggregateError,
  typeData,
  typeTotal,
  typeLoading,
  typeError,
  typeQuality,
  challenges,
  rerankLoading,
  rerankDegraded,
  rerankApplied,
  pendingRerankLevel,
  runRerank,
  sourceOptions,
  scriptType,
  imageFilterType,
  displayData,
  filterActive,
  switchTab,
  onPageChange,
  retry,
  onFilterSources,
  onFilterTitle,
  onFilterFilters,
  resetFilters,
} = useSearchResults()

/** 结果质量信息：全部态取聚合响应，分类态取分类响应 */
const quality = computed(() => (aggregate.value ? aggregateVO.value?.quality : typeQuality.value))
const captchaVisible = ref(false)
const activeChallenge = computed(() => challenges.value[0] ?? null)

watch(
  () => challenges.value[0]?.id,
  (id) => {
    if (id) {
      captchaVisible.value = true
    }
  },
  { immediate: true },
)

function onCaptchaVerified() {
  const level = pendingRerankLevel.value
  if (level) {
    runRerank(level)
  } else {
    retry()
  }
}

function onCaptchaClose() {
  pendingRerankLevel.value = null
  captchaVisible.value = false
}

/** 右栏点击热词/历史/相关搜索：以新关键词发起检索 */
function onAsideSearch(keyword: string) {
  const value = keyword.trim()
  if (!value) return
  pushSearchState((path) => router.push(path), {
    ...state.value,
    keyword: value,
    page: 1,
  })
}
</script>

<template>
  <div class="nx-search-page">
    <div class="nx-search-container">
      <!-- 左：来源书脊 -->
      <SourceTabs :tabs="tabsWithCount" :active="state.type" @change="switchTab" />

      <!-- 右：目录条目 -->
      <main class="nx-search-main">
        <div class="nx-search-head">
          <p class="nx-eyebrow">检索 · Results</p>

          <h1 class="nx-search-query">
            <span class="nx-search-query-mark">「</span>{{ state.keyword }}<span class="nx-search-query-mark">」</span>
          </h1>
          <p class="nx-search-sub nx-num">
            {{ aggregate ? '四源并发聚合' : `${TABS.find((t) => t.value === state.type)?.label ?? ''}来源` }}
            <template v-if="!aggregate && typeTotal > 0"> · 约 {{ typeTotal }} 条</template>
          </p>
        </div>

        <!-- 质量提示（A4.2）：去重/死链数量与降级来源 -->
        <SearchQualityNotice v-if="state.type !== 'anime'" :quality="quality" />

        <!-- 全部态：四源分区 -->
        <AggregateResults
          v-if="aggregate"
          :vo="aggregateVO"
          :loading="aggregateLoading"
          :error="aggregateError"
          @retry="retry"
          @switch-tab="switchTab"
        />

        <!-- 分类态：单源独立分页 + 结果筛选 -->
        <CategoryResults
          v-else
          :type="state.type"
          :data="typeData"
          :display-data="displayData"
          :total="typeTotal"
          :page="state.page"
          :loading="typeLoading"
          :error="typeError"
          :title="state.title"
          :sources="state.sources"
          :source-options="sourceOptions"
          :filters="state.filters"
          :show-sources="scriptType && state.type !== 'anime'"
          :show-script-filters="imageFilterType"
          :filter-active="filterActive"
          :per-page-only="!scriptType || Boolean(state.title)"
          :rerank-loading="rerankLoading"
          :rerank-applied="rerankApplied"
          :rerank-degraded="rerankDegraded"
          @rerank="runRerank"
          @retry="retry"
          @page-change="onPageChange"
          @update:title="onFilterTitle"
          @update:sources="onFilterSources"
          @update:filters="onFilterFilters"
          @reset="resetFilters"
        />
      </main>

      <!-- 右栏：相关搜索 / 最近搜索 / 热搜（需求 R10） -->
      <SearchAside :keyword="state.keyword" @search="onAsideSearch" />
    </div>

    <CaptchaChallengeModal
      :visible="captchaVisible"
      :challenge="activeChallenge"
      @close="onCaptchaClose"
      @verified="onCaptchaVerified"
    />
  </div>
</template>

<style scoped>
.nx-search-page {
  padding: 32px 20px 72px;
}
.nx-search-container {
  max-width: 1320px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: 168px minmax(0, 1fr) 232px;
  gap: 44px;
  align-items: start;
}

/* ---- 右侧目录条目 ---- */
.nx-search-main {
  min-width: 0;
}
.nx-search-head {
  border-bottom: 1px solid var(--nx-ink);
  padding-bottom: 16px;
}
.nx-search-query {
  font-family: var(--nx-font-display);
  font-size: clamp(22px, 3.4vw, 34px);
  font-weight: 700;
  line-height: 1.25;
  margin: 10px 0 0;
  color: var(--nx-ink);
  word-break: break-word;
}
.nx-search-query-mark {
  color: var(--nx-ink-3);
}
.nx-search-sub {
  margin: 8px 0 0;
  font-size: 12px;
  letter-spacing: 0.04em;
  color: var(--nx-ink-3);
}

/* 中等屏隐藏右栏，保证结果区宽度 */
@media (max-width: 1100px) {
  .nx-search-container {
    grid-template-columns: 168px minmax(0, 1fr);
  }
  .nx-search-container > .nx-aside {
    display: none;
  }
}

@media (max-width: 860px) {
  .nx-search-page {
    padding: 20px 16px 56px;
  }
  .nx-search-container {
    grid-template-columns: 1fr;
    gap: 20px;
  }
}
</style>
