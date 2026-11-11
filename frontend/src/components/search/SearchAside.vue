<script setup lang="ts">
// 搜索结果页右栏（需求 R10）：相关搜索 + 最近搜索 + 热搜
// 数据失败一律静默降级为空区块，不影响主结果展示
import { computed, onMounted, ref, watch } from 'vue'
import {
  clearSearchHistory,
  deleteSearchHistory,
  getHotKeywords,
  getSearchHistory,
  getSearchSuggestions,
  type HotKeyword,
  type SearchHistoryItem,
} from '../../api/search'
import { useAuthStore } from '../../stores/auth'

const props = defineProps<{ keyword: string }>()

const emit = defineEmits<{
  (e: 'search', keyword: string): void
}>()

const auth = useAuthStore()
const hot = ref<HotKeyword[]>([])
const history = ref<SearchHistoryItem[]>([])
const suggestions = ref<HotKeyword[]>([])
/** 匿名用户的本地历史（PRD：历史本地与云端双份，未登录也能看到最近搜索） */
const localHistory = ref<string[]>([])

const HISTORY_KEY = 'nx_search_history'
const HISTORY_MAX = 10

const recentVisible = computed(() =>
  auth.loginUser ? history.value.length > 0 : localHistory.value.length > 0,
)

onMounted(async () => {
  localHistory.value = readLocalHistory()
  await auth.ensureLoaded()
  rememberLocal(props.keyword)
  await Promise.all([loadHot(), loadHistory(), loadSuggestions(props.keyword)])
})

watch(
  () => props.keyword,
  async (keyword) => {
    rememberLocal(keyword)
    await Promise.all([loadSuggestions(keyword), loadHistory()])
  },
)

function readLocalHistory(): string[] {
  try {
    const parsed = JSON.parse(localStorage.getItem(HISTORY_KEY) || '[]')
    return Array.isArray(parsed) ? parsed.filter((item) => typeof item === 'string').slice(0, HISTORY_MAX) : []
  } catch {
    return []
  }
}

/** 记录到本地历史：同一关键词去重并置顶，最多保留 10 条 */
function rememberLocal(keyword: string) {
  const value = keyword.trim()
  if (!value) return
  const list = readLocalHistory().filter((item) => item !== value)
  list.unshift(value)
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(list.slice(0, HISTORY_MAX)))
  } catch {
    // 隐私模式等场景 localStorage 不可用，忽略即可
  }
  localHistory.value = list.slice(0, HISTORY_MAX)
}

function removeLocal(keyword: string) {
  const list = readLocalHistory().filter((item) => item !== keyword)
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(list))
  } catch {
    // 同上
  }
  localHistory.value = list
}

function clearLocal() {
  try {
    localStorage.removeItem(HISTORY_KEY)
  } catch {
    // 同上
  }
  localHistory.value = []
}

async function loadHot() {
  try {
    hot.value = await getHotKeywords(8)
  } catch {
    hot.value = []
  }
}

async function loadSuggestions(keyword: string) {
  if (!keyword.trim()) {
    suggestions.value = []
    return
  }
  try {
    suggestions.value = await getSearchSuggestions(keyword.trim(), 6)
  } catch {
    suggestions.value = []
  }
}

async function loadHistory() {
  if (!auth.loginUser) {
    history.value = []
    localHistory.value = readLocalHistory()
    return
  }
  try {
    history.value = await getSearchHistory(10)
  } catch {
    history.value = []
  }
}

async function onRemoveHistory(item: SearchHistoryItem) {
  try {
    await deleteSearchHistory(item.id)
    history.value = history.value.filter((row) => row.id !== item.id)
  } catch {
    // 删除失败保留原列表，错误提示由请求拦截器统一给出
  }
}

async function onClearHistory() {
  if (!auth.loginUser) {
    clearLocal()
    return
  }
  try {
    await clearSearchHistory()
    history.value = []
  } catch {
    // 同上
  }
}
</script>

<template>
  <aside class="nx-aside">
    <section v-if="suggestions.length" class="nx-aside-block">
      <p class="nx-eyebrow">相关搜索</p>
      <button
        v-for="item in suggestions"
        :key="item.keyword"
        type="button"
        class="nx-aside-link"
        @click="emit('search', item.keyword)"
      >
        {{ item.keyword }}
      </button>
    </section>

    <section v-if="recentVisible" class="nx-aside-block">
      <div class="nx-aside-head">
        <p class="nx-eyebrow">最近搜索</p>
        <button type="button" class="nx-aside-clear" @click="onClearHistory">清空</button>
      </div>
      <!-- 登录用户：云端历史，可逐条删除 -->
      <template v-if="auth.loginUser">
        <div v-for="item in history" :key="item.id" class="nx-aside-row">
          <button type="button" class="nx-aside-link" @click="emit('search', item.keyword)">
            {{ item.keyword }}
          </button>
          <button type="button" class="nx-aside-remove" title="删除该记录" @click="onRemoveHistory(item)">
            ×
          </button>
        </div>
      </template>
      <!-- 匿名用户：本地历史，只存在浏览器里 -->
      <template v-else>
        <div v-for="word in localHistory" :key="word" class="nx-aside-row">
          <button type="button" class="nx-aside-link" @click="emit('search', word)">
            {{ word }}
          </button>
          <button type="button" class="nx-aside-remove" title="删除该记录" @click="removeLocal(word)">
            ×
          </button>
        </div>
      </template>
    </section>

    <section v-if="hot.length" class="nx-aside-block">
      <p class="nx-eyebrow">热搜</p>
      <button
        v-for="(item, i) in hot"
        :key="item.keyword"
        type="button"
        class="nx-aside-link nx-hot-row"
        @click="emit('search', item.keyword)"
      >
        <span class="nx-num nx-hot-no">{{ i + 1 }}</span>
        <span class="nx-hot-word">{{ item.keyword }}</span>
      </button>
    </section>
  </aside>
</template>

<style scoped>
.nx-aside {
  position: sticky;
  top: 84px;
  display: flex;
  flex-direction: column;
  gap: 22px;
}
.nx-aside-block {
  border-top: 1px solid var(--nx-rule);
  padding-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.nx-aside-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.nx-aside-head .nx-eyebrow {
  margin: 0;
}
.nx-aside-clear,
.nx-aside-remove {
  border: none;
  background: none;
  padding: 0;
  color: var(--nx-ink-3);
  font-size: 12px;
  cursor: pointer;
}
.nx-aside-clear:hover,
.nx-aside-remove:hover {
  color: var(--nx-seal);
}
.nx-aside-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.nx-aside-link {
  border: none;
  background: none;
  padding: 0;
  text-align: left;
  font-family: var(--nx-font);
  font-size: 13px;
  color: var(--nx-ink-2);
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: color 120ms ease;
}
.nx-aside-link:hover {
  color: var(--nx-seal);
}
.nx-hot-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
}
.nx-hot-no {
  font-size: 11px;
  color: var(--nx-ink-3);
  flex-shrink: 0;
}
.nx-hot-word {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
