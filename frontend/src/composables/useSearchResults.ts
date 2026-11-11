import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { parseSearchState, pushSearchState, type SearchState } from './useSearchState'
import { searchAll, searchByType, getSearchSources } from '../api/search'
import type { SearchVO, SearchQuality, WebResult, Picture, SearchSourceOption } from '../api/search'
import type { GalleryCardItem } from '../api/gallery'
import type { PostVO } from '../api/post'
import type { UserVO } from '../api/user'
import type { SourceTab } from '../components/search/SourceTabs.vue'
import { useFavoriteStore } from '../stores/favorite'

/**
 * 搜索结果页状态与数据加载（PRD §10.3）
 * <p>URL query（q/type/page/sources/title）为唯一事实源；视图组件只负责展示。</p>
 */
export function useSearchResults() {
  const route = useRoute()
  const router = useRouter()
  const favoriteStore = useFavoriteStore()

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
  /** 分类态的结果质量信息（独立分页接口目前不返回，仅 /search/type 有值） */
  const typeQuality = ref<SearchQuality | null>(null)

  // ---------- 结果页筛选（状态统一由 URL query 持有，见 useSearchState） ----------
  // 脚本源筛选：源很多时按源收敛（服务端筛选，分页总数同步收敛）
  const sourceOptions = ref<SearchSourceOption[]>([])
  const scriptType = computed(() => state.value.type === 'illustration' || state.value.type === 'album')
  const selectedSources = computed(() => state.value.sources)

  /** 取条目标题（用户条目用 userName 兜底） */
  function titleOf(item: unknown): string {
    const record = item as Record<string, unknown>
    return String(record?.title ?? record?.userName ?? '')
  }

  // 标题多关键字：空格/逗号/加号分隔，全部命中（AND）；仅作用于当前结果页
  const filterTerms = computed(() =>
    state.value.title
      .split(/[\s,，、;；|+/]+/)
      .map((t) => t.trim().toLowerCase())
      .filter(Boolean),
  )

  /** 前端标题筛选后的展示数据 */
  const displayData = computed(() => {
    if (!filterTerms.value.length) {
      return typeData.value
    }
    return (typeData.value as unknown[]).filter((item) => {
      const title = titleOf(item).toLowerCase()
      return filterTerms.value.every((term) => title.includes(term))
    }) as typeof typeData.value
  })

  const filterActive = computed(() => filterTerms.value.length > 0 || selectedSources.value.length > 0)

  // 编号与首页来源书脊一致：网页 01 / 帖子 02 / 用户 03 / 图片 04
  const TABS: SourceTab[] = [
    { value: '', label: '全部', icon: '✦', no: '✦' },
    { value: 'web', label: '网页', icon: '🌐', no: '01' },
    { value: 'post', label: '帖子', icon: '📝', no: '02' },
    { value: 'user', label: '用户', icon: '👤', no: '03' },
    { value: 'picture', label: '图片', icon: '🖼', no: '04' },
    // A2.3 脚本源：插画（yande.re+pixiv 合并）与图集（cosplay 专栏）
    { value: 'illustration', label: '插画', icon: '🎨', no: '05' },
    { value: 'album', label: '图集', icon: '📸', no: '06' },
  ]

  /** 带计数的 Tab 定义（分类态时对应 Tab 显示总数） */
  const tabsWithCount = computed(() =>
    TABS.map((tab) => ({
      ...tab,
      count: tab.value !== '' && tab.value === state.value.type ? typeTotal.value : undefined,
    })),
  )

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
      // 所有类型统一走 /search/type：门面内做去重/死链过滤并返回 quality，
      // 避免 web/picture 走独立接口时拿不到质量信息
      const vo = await searchByType({
        searchText: keyword,
        type,
        current: page,
        pageSize: 10,
        // 源筛选：仅脚本源生效，服务端只跑选中脚本，分页总数同步收敛
        sources: selectedSources.value.length ? selectedSources.value : undefined,
      })
      typeData.value = (vo.dataList ?? []) as typeof typeData.value
      // 总数：脚本源可回传真实总数；拿不到时为渐进估算值
      typeTotal.value = Number(vo.total ?? typeData.value.length)
      typeQuality.value = vo.quality ?? null
      // 收藏状态随响应内嵌字段一次回填
      syncFavoriteState(type, vo.dataList ?? [], vo.favoritedKeys)
    } catch {
      typeError.value = true
      message.warning('该来源暂时不可用，已展示其他来源结果')
    } finally {
      typeLoading.value = false
    }
  }

  // ---------- URL 状态变化驱动数据加载 ----------
  // 依赖 keyword/type/page + 选中源：任一变化都重新加载分类态
  watch(
    () => [state.value.keyword, state.value.type, state.value.page, selectedSources.value.join(',')],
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

  // 类型变化：加载该类型可选来源（仅脚本源有来源概念）
  watch(
    () => state.value.type,
    (type) => {
      if (type === 'illustration' || type === 'album') {
        loadSourceOptions(type)
      } else {
        sourceOptions.value = []
      }
    },
    { immediate: true },
  )

  async function loadSourceOptions(type: string) {
    try {
      sourceOptions.value = await getSearchSources(type)
    } catch {
      sourceOptions.value = []
    }
  }

  /** 以当前状态为基础回写 URL（筛选条件统一收敛于此，URL 为唯一事实源） */
  function updateSearch(patch: Partial<SearchState>) {
    pushSearchState((path) => router.replace(path), {
      keyword: state.value.keyword,
      type: state.value.type,
      page: state.value.page,
      sources: state.value.sources,
      title: state.value.title,
      ...patch,
    })
  }

  /** 来源筛选变化：写入 URL 并回到第 1 页（主 watch 依赖选中源，会触发重载） */
  function onFilterSources(value: string[]) {
    updateSearch({ sources: value, page: 1 })
  }

  /** 标题筛选变化：写入 URL（前端筛选，不重置页码） */
  function onFilterTitle(value: string) {
    updateSearch({ title: value })
  }

  function resetFilters() {
    updateSearch({ sources: [], title: '', page: 1 })
  }

  function switchTab(type: string) {
    // "查看更多"等价于切 Tab（本地切换，不重发全量请求）；切换类型时清空筛选
    updateSearch({ type, page: 1, sources: [], title: '' })
  }

  function onPageChange(page: number) {
    // 翻页才更新 URL 并重发分类请求（保留当前筛选）
    updateSearch({ page })
  }

  function retry() {
    if (aggregate.value) {
      loadAggregate()
    } else {
      loadByType()
    }
  }

  return {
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
    sourceOptions,
    scriptType,
    displayData,
    filterActive,
    switchTab,
    onPageChange,
    retry,
    onFilterSources,
    onFilterTitle,
    resetFilters,
  }
}
