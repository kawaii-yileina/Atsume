import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { parseSearchState, pushSearchState, type SearchState } from './useSearchState'
import {
  searchAll,
  searchByType,
  rerankSearch,
  getSearchSources,
  hasActiveFilters,
  type SearchFilters,
  type RerankLevel,
} from '../api/search'
import type {
  SearchVO,
  SearchQuality,
  WebResult,
  WebRerankItem,
  Picture,
  SearchSourceOption,
} from '../api/search'
import type { GalleryCardItem } from '../api/gallery'
import type { WorkItem } from '../api/work'
import type { CaptchaChallenge } from '../api/captcha'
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
  const typeData = ref<WebResult[] | PostVO[] | UserVO[] | Picture[]
    | GalleryCardItem[] | WorkItem[]>([])
  const typeTotal = ref(0)
  const typeLoading = ref(false)
  const typeError = ref(false)
  /** 分类态的结果质量信息（独立分页接口目前不返回，仅 /search/type 有值） */
  const typeQuality = ref<SearchQuality | null>(null)
  const challenges = ref<CaptchaChallenge[]>([])

  // ---------- 网页 AI 重排（用户主动触发，不改变 URL 和普通搜索链路） ----------
  const rerankData = ref<WebRerankItem[] | null>(null)
  const rerankLoading = ref(false)
  const rerankError = ref(false)
  const rerankDegraded = ref(false)
  const rerankApplied = computed(() => rerankData.value !== null)
  /** 重排因人工验证中断时记录 level，验证完成后自动重试 */
  const pendingRerankLevel = ref<RerankLevel | null>(null)
  /** 防止旧查询/旧页面的慢响应覆盖当前页面 */
  let rerankGeneration = 0

  // ---------- 结果页筛选（状态统一由 URL query 持有，见 useSearchState） ----------
  // 脚本源筛选：源很多时按源收敛（服务端筛选，分页总数同步收敛）
  const sourceOptions = ref<SearchSourceOption[]>([])
  const scriptType = computed(() => ['illustration', 'album', 'novel', 'comic', 'anime', 'drama']
    .includes(state.value.type))
  const imageFilterType = computed(() => state.value.type === 'illustration' || state.value.type === 'album')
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

  /** 前端标题筛选后的展示数据；AI 重排结果优先于原始分页结果 */
  const displayData = computed(() => {
    const source = (rerankData.value as typeof typeData.value | null) ?? typeData.value
    if (!filterTerms.value.length) {
      return source
    }
    return (source as unknown[]).filter((item) => {
      const title = titleOf(item).toLowerCase()
      return filterTerms.value.every((term) => title.includes(term))
    }) as typeof typeData.value
  })

  const filterActive = computed(
    () =>
      filterTerms.value.length > 0 ||
      selectedSources.value.length > 0 ||
      hasActiveFilters(state.value.filters),
  )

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
    { value: 'novel', label: '小说', icon: '📖', no: '07' },
    { value: 'comic', label: '漫画', icon: '💬', no: '08' },
    { value: 'anime', label: '番剧', icon: '📺', no: '09' },
    { value: 'drama', label: '连续剧', icon: '🎬', no: '10' },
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
  function resetRerank() {
    rerankGeneration += 1
    rerankData.value = null
    rerankLoading.value = false
    rerankError.value = false
    rerankDegraded.value = false
  }

  async function loadAggregate() {
    resetRerank()
    pendingRerankLevel.value = null
    challenges.value = []
    aggregateLoading.value = true
    aggregateError.value = false
    try {
      aggregateVO.value = await searchAll({ searchText: state.value.keyword })
      // 收藏状态回填（四源各自键规则不同，分开同步）
      const vo = aggregateVO.value
      if (vo) {
        challenges.value = vo.challenges ?? []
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
    resetRerank()
    pendingRerankLevel.value = null
    challenges.value = []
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
        // 统一筛选：由脚本自行映射到源站参数；未声明该维度时脚本忽略
        filters: hasActiveFilters(state.value.filters) ? state.value.filters : undefined,
      })
      typeData.value = (vo.dataList ?? []) as typeof typeData.value
      // 总数：脚本源可回传真实总数；拿不到时为渐进估算值
      typeTotal.value = Number(vo.total ?? typeData.value.length)
      typeQuality.value = vo.quality ?? null
      challenges.value = vo.challenges ?? []
      // 收藏状态随响应内嵌字段一次回填
      syncFavoriteState(type, vo.dataList ?? [], vo.favoritedKeys)
    } catch {
      typeError.value = true
      message.warning('该来源暂时不可用，已展示其他来源结果')
    } finally {
      typeLoading.value = false
    }
  }

  /**
   * 用户主动触发网页 AI 重排。
   * 失败时保留原始顺序，记录控制台日志并提示用户，不静默吞错。
   */
  async function runRerank(level: RerankLevel) {
    if (state.value.type !== 'web' || rerankLoading.value) return
    const generation = rerankGeneration
    const searchText = state.value.keyword
    const current = state.value.page
    pendingRerankLevel.value = level
    rerankLoading.value = true
    rerankError.value = false
    try {
      const result = await rerankSearch({
        searchText,
        current,
        level,
        sources: selectedSources.value.length ? selectedSources.value : undefined,
        filters: hasActiveFilters(state.value.filters) ? state.value.filters : undefined,
      })
      if (generation !== rerankGeneration) return
      if (result.challenges?.length) {
        challenges.value = result.challenges
        resetRerank()
        message.warning('AI 重排需要先完成人机验证')
        return
      }
      if (!result.items?.length) {
        pendingRerankLevel.value = null
        resetRerank()
        message.warning('AI 未找到可用结果，已展示的结果已被还原为原始顺序')
        return
      }
      pendingRerankLevel.value = null
      challenges.value = []
      rerankData.value = result.items
      rerankDegraded.value = result.degraded
      if (result.degraded) {
        message.warning('部分候选未获得完整评分或正文抓取失败，结果已降级展示')
      } else {
        message.success('AI 重排完成')
      }
    } catch (error) {
      if (generation !== rerankGeneration) return
      pendingRerankLevel.value = null
      resetRerank()
      rerankError.value = true
      console.error('[rerank] AI 重排失败', error)
      message.error(
        (error as { message?: string })?.message || 'AI 重排失败，已保留原始顺序',
      )
    } finally {
      if (generation === rerankGeneration) {
        rerankLoading.value = false
      }
    }
  }

  // ---------- URL 状态变化驱动数据加载 ----------
  // 只看服务端请求参数：标题筛选是纯前端行为，不能因每个按键触发 /search 请求
  watch(
    [
      () => state.value.keyword,
      () => state.value.type,
      () => state.value.page,
      () => selectedSources.value.join(','),
      () => JSON.stringify(state.value.filters),
    ],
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
      if (['illustration', 'album', 'novel', 'comic', 'drama'].includes(type)) {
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
      filters: state.value.filters,
      ...patch,
    })
  }

  /** 来源筛选变化：写入 URL 并回到第 1 页（主 watch 依赖选中源，会触发重载） */
  function onFilterSources(value: string[]) {
    updateSearch({ sources: value, page: 1 })
  }

  /** 统一筛选变化：写入 URL 并回到第 1 页（服务端脚本筛选） */
  function onFilterFilters(value: SearchFilters) {
    updateSearch({ filters: value, page: 1 })
  }

  /** 标题筛选变化：写入 URL（前端筛选，不重置页码） */
  function onFilterTitle(value: string) {
    resetRerank()
    updateSearch({ title: value })
  }

  function resetFilters() {
    updateSearch({ sources: [], title: '', filters: {}, page: 1 })
  }

  function switchTab(type: string) {
    // "查看更多"等价于切 Tab（本地切换，不重发全量请求）；切换类型时清空筛选
    updateSearch({ type, page: 1, sources: [], title: '', filters: {} })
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
    challenges,
    rerankLoading,
    rerankError,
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
  }
}
