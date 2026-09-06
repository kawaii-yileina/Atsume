<script setup lang="ts">
// 搜索结果页（PRD §10.3）：
// - URL query（q/type/page）为唯一状态源，刷新/前进后退/复制链接均可还原
// - 全部态：分区展示四源前 N 条；分类态：该源独立分页
// - 单源失败展示错误重试，不影响其他分区
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import SourceTabs, { type SourceTab } from '../components/search/SourceTabs.vue'
import WebResultCard from '../components/search/WebResultCard.vue'
import PostResultCard from '../components/search/PostResultCard.vue'
import UserResultCard from '../components/search/UserResultCard.vue'
import PictureGrid from '../components/search/PictureGrid.vue'
import GalleryGrid from '../components/gallery/GalleryGrid.vue'
import ListState from '../components/search/ListState.vue'
import { parseSearchState, pushSearchState } from '../composables/useSearchState'
import { searchAll, searchByType, searchPictures, searchWeb } from '../api/search'
import type { SearchVO, WebResult, Picture } from '../api/search'
import type { GalleryCardItem } from '../api/gallery'
import type { PostVO } from '../api/post'
import type { UserVO } from '../api/user'

import { useFavoriteStore } from '../stores/favorite'

const route = useRoute()
const router = useRouter()
const favoriteStore = useFavoriteStore()

/**
 * 用搜索响应回填收藏状态（创新特性①）：响应内嵌的 favoritedKeys 标 true，
 * 本页其余条目标 false——整页状态一次到位，卡片组件零额外请求
 */
function syncFavoriteState(type: string, items: unknown[], favoritedKeys?: string[]) {
  favoriteStore.markManyKnown(favoritedKeys ?? [])
  const fkSet = new Set(favoritedKeys ?? [])
  for (const item of items as Record<string, unknown>[]) {
    const key = favoriteStore.keyOf(type, item)
    if (key && !fkSet.has(`${type}:${key}`)) {
      favoriteStore.mark(type, key, false)
    }
  }
}

// ---------- 状态（全部从 URL 派生） ----------
const state = computed(() => parseSearchState(route.query))
const aggregate = computed(() => state.value.type === '')

// ---------- 聚合态数据 ----------
const aggregateVO = ref<SearchVO | null>(null)
const aggregateLoading = ref(false)
const aggregateError = ref(false)

// ---------- 分类态数据 ----------
const typeData = ref<WebResult[] | PostVO[] | UserVO[] | Picture[] | GalleryCardItem[]>([])
const typeTotal = ref(0)
const typeLoading = ref(false)
const typeError = ref(false)

const TABS: SourceTab[] = [
  { value: '', label: '全部', icon: '✦' },
  { value: 'web', label: '网页', icon: '🌐' },
  { value: 'post', label: '帖子', icon: '📝' },
  { value: 'user', label: '用户', icon: '👤' },
  { value: 'picture', label: '图片', icon: '🖼' },
  // A2.3 脚本源：插画（yande.re+pixiv 合并）与图集（cosplay 专栏）
  { value: 'illustration', label: '插画', icon: '🎨' },
  { value: 'album', label: '图集', icon: '📸' },
]

const activeTypeCount = computed(() => typeTotal.value)

/** 带计数的 Tab 定义（分类态时对应 Tab 显示总数） */
const tabsWithCount = computed(() =>
  TABS.map((tab) => ({
    ...tab,
    count: tab.value !== '' && tab.value === state.value.type ? activeTypeCount.value : undefined,
  })),
)

// ---------- 数据加载 ----------
async function loadAggregate() {
  aggregateLoading.value = true
  aggregateError.value = false
  try {
    aggregateVO.value = await searchAll({ searchText: state.value.keyword })
    // 收藏状态回填（四源各自键规则不同，分开同步）
    const vo = aggregateVO.value
    if (vo) {
      syncFavoriteState('web', vo.webList ?? [], vo.favoritedKeys)
      syncFavoriteState('post', vo.postList ?? [], vo.favoritedKeys)
      syncFavoriteState('user', vo.userList ?? [], vo.favoritedKeys)
      syncFavoriteState('picture', vo.pictureList ?? [], vo.favoritedKeys)
    }
  } catch {
    aggregateError.value = true
  } finally {
    aggregateLoading.value = false
  }
}

async function loadByType() {
  const keyword = state.value.keyword
  const page = state.value.page
  typeLoading.value = true
  typeError.value = false
  try {
    const type = state.value.type
    // web/picture 为爬虫源走独立分页接口；post/user 走 /search/type
    if (type === 'web') {
      const result = await searchWeb({ searchText: keyword, current: page, pageSize: 10 })
      typeData.value = result.records
      typeTotal.value = Number(result.total)
      // web 源独立接口无内嵌收藏键，走批量兜底（一次 IO）
      await favoriteStore.ensureKnown(
        (result.records as unknown[]).map((item) => ({
          type: 'web',
          key: favoriteStore.keyOf('web', item as Record<string, unknown>) ?? '',
        })),
      )
    } else if (type === 'picture') {
      const result = await searchPictures({ searchText: keyword, current: page, pageSize: 10 })
      typeData.value = result.records
      typeTotal.value = Number(result.total)
      // picture 源独立接口无内嵌收藏键，走批量兜底（一次 IO）
      await favoriteStore.ensureKnown(
        (result.records as unknown[]).map((item) => ({
          type: 'picture',
          key: favoriteStore.keyOf('picture', item as Record<string, unknown>) ?? '',
        })),
      )
    } else {
      const vo = await searchByType({ searchText: keyword, type, current: page, pageSize: 10 })
      typeData.value = (vo.dataList ?? []) as typeof typeData.value
      // 渐进式总数：脚本/爬虫源为估算值（有下一页时预支一页），保证分页器可翻页
      typeTotal.value = Number(vo.total ?? typeData.value.length)
      // 收藏状态随响应内嵌字段一次回填
      syncFavoriteState(type, vo.dataList ?? [], vo.favoritedKeys)
    }
  } catch {
    typeError.value = true
    message.warning('该来源暂时不可用，已展示其他来源结果')
  } finally {
    typeLoading.value = false
  }
}

// ---------- URL 状态变化驱动数据加载 ----------
watch(
  () => [state.value.keyword, state.value.type],
  ([keyword, type]) => {
    if (!keyword) return
    if (type === '') {
      loadAggregate()
    } else {
      loadByType()
    }
  },
  { immediate: true },
)

// ---------- 交互 ----------
function switchTab(type: string) {
  // "查看更多"等价于切 Tab（本地切换，不重发全量请求）
  pushSearchState((path) => router.replace(path), {
    keyword: state.value.keyword,
    type,
    page: 1,
  })
}

function onPageChange(page: number) {
  // 翻页才更新 URL 并重发分类请求
  pushSearchState((path) => router.replace(path), {
    keyword: state.value.keyword,
    type: state.value.type,
    page,
  })
}

function retry() {
  if (aggregate.value) {
    loadAggregate()
  } else {
    loadByType()
  }
}
</script>

<template>
  <div class="nx-search-page">
    <div class="nx-search-container">
      <!-- Tab 切换 -->
      <SourceTabs :tabs="tabsWithCount" :active="state.type" @change="switchTab" />

      <!-- 全部态：四源分区 -->
      <template v-if="aggregate">
        <ListState
          :loading="aggregateLoading"
          :error="aggregateError"
          :empty="!aggregateLoading && !aggregateError && !aggregateVO"
          empty-text="换个关键词试试"
          @retry="retry"
        />
        <template v-if="aggregateVO && !aggregateLoading">
          <!-- 网页结果分区 -->
          <section v-if="aggregateVO.webList?.length" class="nx-section">
            <div class="nx-section-head">
              <h2>🌐 网页结果</h2>
              <a-button type="link" size="small" @click="switchTab('web')">查看更多 →</a-button>
            </div>
            <div class="nx-card-list">
              <web-result-card
                v-for="(item, i) in aggregateVO.webList.slice(0, 6)"
                :key="item.url + i"
                :result="item"
                :style="{ animationDelay: `${i * 60}ms` }"
              />
            </div>
          </section>

          <!-- 帖子分区 -->
          <section v-if="aggregateVO.postList?.length" class="nx-section">
            <div class="nx-section-head">
              <h2>📝 帖子</h2>
              <a-button type="link" size="small" @click="switchTab('post')">查看更多 →</a-button>
            </div>
            <div class="nx-card-list">
              <post-result-card
                v-for="(item, i) in aggregateVO.postList.slice(0, 6)"
                :key="item.id"
                :post="item"
                :style="{ animationDelay: `${i * 60}ms` }"
              />
            </div>
          </section>

          <!-- 用户分区 -->
          <section v-if="aggregateVO.userList?.length" class="nx-section">
            <div class="nx-section-head">
              <h2>👤 用户</h2>
              <a-button type="link" size="small" @click="switchTab('user')">查看更多 →</a-button>
            </div>
            <div class="nx-card-list">
              <user-result-card v-for="item in aggregateVO.userList.slice(0, 4)" :key="item.id" :user="item" />
            </div>
          </section>

          <!-- 图片分区 -->
          <section v-if="aggregateVO.pictureList?.length" class="nx-section">
            <div class="nx-section-head">
              <h2>🖼 图片</h2>
              <a-button type="link" size="small" @click="switchTab('picture')">查看更多 →</a-button>
            </div>
            <picture-grid :pictures="aggregateVO.pictureList" />
          </section>

          <!-- 全部为空 -->
          <a-empty
            v-if="!aggregateLoading && !aggregateVO?.webList?.length && !aggregateVO?.postList?.length
              && !aggregateVO?.userList?.length && !aggregateVO?.pictureList?.length"
            description="没有找到相关结果，换个关键词试试"
            class="nx-all-empty"
          />
        </template>
      </template>

      <!-- 分类态：独立分页列表 -->
      <template v-else>
        <ListState
          :loading="typeLoading"
          :error="typeError"
          :empty="!typeLoading && !typeError && typeData.length === 0"
          @retry="retry"
        />
        <div v-if="!typeLoading && typeData.length" class="nx-card-list nx-type-list nx-fade-up">
          <template v-if="state.type === 'web'">
            <web-result-card v-for="(item, i) in (typeData as WebResult[])" :key="i" :result="item" />
          </template>
          <template v-else-if="state.type === 'post'">
            <post-result-card v-for="item in (typeData as PostVO[])" :key="item.id" :post="item" />
          </template>
          <template v-else-if="state.type === 'user'">
            <user-result-card v-for="item in (typeData as UserVO[])" :key="item.id" :user="item" />
          </template>
          <template v-else-if="state.type === 'picture'">
            <picture-grid :pictures="typeData as Picture[]" />
          </template>
          <template v-else-if="state.type === 'illustration' || state.type === 'album'">
            <gallery-grid :items="typeData as GalleryCardItem[]" />
          </template>
        </div>

        <!-- 分类态分页器 -->
        <div v-if="typeTotal > 0" class="nx-pagination">
          <a-pagination
            :current="state.page"
            :page-size="10"
            :total="Math.min(typeTotal, 10000)"
            @change="onPageChange"
          />
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.nx-search-page {
  padding: 24px 16px 48px;
}
.nx-search-container {
  max-width: 900px;
  margin: 0 auto;
}
.nx-section {
  margin-top: 20px;
}
.nx-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.nx-section-head h2 {
  font-size: 16px;
  margin: 0 0 8px;
}
.nx-card-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 12px;
}
.nx-pagination {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}
.nx-all-empty {
  margin-top: 64px;
}
</style>
