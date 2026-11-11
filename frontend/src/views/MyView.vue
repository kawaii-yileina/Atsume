<script setup lang="ts">
// 个人中心：我的帖子 / 我的收藏 / 跨源收藏夹（创新特性①）/ 订阅更新流（创新特性②）四 Tab
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { BellOutlined, DeleteOutlined, SyncOutlined } from '@ant-design/icons-vue'
import PostResultCard from '../components/search/PostResultCard.vue'
import ListState from '../components/search/ListState.vue'
import { useAuthStore } from '../stores/auth'
import { listMyPosts, listMyFavour, type PostVO } from '../api/post'
import { listMyFavorites, removeFavorite, type FavoriteItemVO } from '../api/agent'
import {
  addSubscription,
  checkSubscription,
  listSubscriptions,
  markSubscriptionRead,
  removeSubscription,
  type SubscriptionVO,
} from '../api/subscription'
import { clearMyTasteProfile, getMyTasteProfile, type TasteProfile } from '../api/taste'

const auth = useAuthStore()
const router = useRouter()

const activeTab = ref<'posts' | 'favour' | 'library' | 'subs' | 'taste'>('posts')
const posts = ref<PostVO[]>([])
const loading = ref(false)
const error = ref(false)

// ---- 跨源收藏 ----
const favorites = ref<FavoriteItemVO[]>([])
const favType = ref('')
const favTotal = ref(0)

// ---- 订阅更新流（A2.4） ----
const subs = ref<SubscriptionVO[]>([])
const subType = ref('album')
const subKeyword = ref('')
const subLoading = ref(false)
const subChecking = ref(0)

// ---- 我的画像（A3.1，隐私红线：可查看/可清除） ----
const taste = ref<TasteProfile | null>(null)
const tasteLoading = ref(false)

const SUB_TYPE_OPTIONS = [
  { value: 'album', label: '图集专栏' },
  { value: 'illustration', label: '插画' },
  { value: 'picture', label: '图片' },
  { value: 'web', label: '网页' },
]
const TYPE_LABELS: Record<string, string> = {
  post: '帖子',
  user: '用户',
  web: '网页',
  picture: '图片',
  album: '图集',
  illustration: '插画',
}

const empty = computed(() => !loading.value && !error.value && posts.value.length === 0)
const favEmpty = computed(() => !loading.value && !error.value && favorites.value.length === 0)
const subEmpty = computed(() => !subLoading.value && subs.value.length === 0)
/** 订阅 Tab 红点：未读总数 */
const subsUnread = computed(() => subs.value.reduce((sum, item) => sum + (item.newCount || 0), 0))

async function load() {
  if (!auth.loginUser) {
    return
  }
  loading.value = true
  error.value = false
  try {
    if (activeTab.value === 'library') {
      const result = await listMyFavorites(1, 20, favType.value)
      favorites.value = result.records
      favTotal.value = Number(result.total)
    } else if (activeTab.value === 'posts') {
      const result = await listMyPosts(1, 10)
      posts.value = result.records
    } else if (activeTab.value === 'favour') {
      // 帖子收藏（与"跨源收藏夹"不同：这里只含站内帖子）
      const result = await listMyFavour(1, 10)
      posts.value = result.records
    } else if (activeTab.value === 'subs') {
      subLoading.value = true
      subs.value = await listSubscriptions()
    } else if (activeTab.value === 'taste') {
      taste.value = await getMyTasteProfile()
    } else {
      posts.value = []
    }
  } catch {
    error.value = true
  } finally {
    loading.value = false
    subLoading.value = false
  }
}

async function onDeleteFavorite(item: FavoriteItemVO) {
  await removeFavorite(item.id)
  message.success('已取消收藏')
  await load()
}

// ---- 订阅操作 ----
async function onAddSub() {
  const keyword = subKeyword.value.trim()
  if (!keyword) {
    message.warning('请输入订阅关键词')
    return
  }
  try {
    await addSubscription({ searchType: subType.value, keyword })
    subKeyword.value = ''
    message.success('订阅成功，源更新后小红点会提醒你')
    await load()
  } catch {
    message.error('订阅失败（关键词可能已订阅）')
  }
}

async function onDeleteSub(item: SubscriptionVO) {
  await removeSubscription(item.id)
  message.success('已取消订阅')
  await load()
}

/** 立即检查：后端拉最新一页并 diff */
async function onCheckSub(item: SubscriptionVO) {
  subChecking.value = item.id
  try {
    const updated = await checkSubscription(item.id)
    const index = subs.value.findIndex((s) => s.id === item.id)
    if (index >= 0) subs.value[index] = updated
    message.success(updated.newCount > 0 ? `发现 ${updated.newCount} 条新内容` : '暂无新内容')
  } catch {
    message.error('检查失败，请稍后重试')
  } finally {
    subChecking.value = 0
  }
}

/** 一键清除画像（隐私红线） */
async function onClearTaste() {
  await clearMyTasteProfile()
  taste.value = await getMyTasteProfile()
  message.success('画像已清除，后续行为会重新沉淀')
}

/** 查看更新：清红点并跳到对应搜索页 */
async function onOpenSub(item: SubscriptionVO) {
  if (item.newCount > 0) {
    await markSubscriptionRead(item.id)
  }
  await router.push({ path: '/search', query: { q: item.keyword, type: item.searchType } })
}

watch(activeTab, load)
onMounted(load)
</script>

<template>
  <div class="nx-my-page">
    <a-tabs v-model:active-key="activeTab">
      <a-tab-pane key="posts" tab="我的帖子" />
      <a-tab-pane key="favour" tab="我的收藏" />
      <a-tab-pane key="library" tab="跨源收藏夹" />
      <a-tab-pane key="subs">
        <template #tab>
          <a-badge :count="subsUnread" :offset="[10, -2]" size="small">
            <span>订阅</span>
          </a-badge>
        </template>
      </a-tab-pane>
      <a-tab-pane key="taste" tab="我的画像" />
    </a-tabs>

    <!-- 订阅更新流（A2.4）：关键词红点 + 立即检查 + 点击直达 -->
    <template v-if="activeTab === 'subs'">
      <div class="nx-sub-add">
        <a-select v-model:value="subType" :options="SUB_TYPE_OPTIONS" style="width: 120px" size="small" />
        <a-input
          v-model:value="subKeyword"
          placeholder="订阅关键词，如：elaina、rem"
          size="small"
          style="max-width: 240px"
          @press-enter="onAddSub"
        />
        <a-button type="primary" size="small" @click="onAddSub">
          <bell-outlined /> 订阅
        </a-button>
      </div>
      <ListState
        :loading="subLoading"
        :error="error"
        :empty="subEmpty"
        empty-text="还没有订阅；把喜欢的关键词订上，源更新自动提醒"
        @retry="load"
      />
      <div v-if="subs.length" class="nx-lib-list">
        <div v-for="item in subs" :key="item.id" class="nx-lib-item nx-fade-up nx-sub-item" @click="onOpenSub(item)">
          <a-badge :count="item.newCount" :offset="[-4, 4]" size="small">
            <div class="nx-sub-icon">
              <bell-outlined />
            </div>
          </a-badge>
          <div class="nx-lib-info">
            <p class="nx-lib-title">{{ item.keyword }}</p>
            <p class="nx-lib-meta">
              <a-tag color="cyan">{{ TYPE_LABELS[item.searchType] || item.searchType }}</a-tag>
              <span class="nx-lib-tag">{{ item.lastSyncTime ? `上次检查 ${item.lastSyncTime.slice(5, 16).replace('T', ' ')}` : '尚未检查' }}</span>
            </p>
          </div>
          <div class="nx-lib-actions" @click.stop>
            <a-button type="text" size="small" :loading="subChecking === item.id" @click="onCheckSub(item)">
              <sync-outlined /> 检查
            </a-button>
            <a-button type="text" size="small" danger @click="onDeleteSub(item)">
              <delete-outlined />
            </a-button>
          </div>
        </div>
      </div>
    </template>

    <!-- 我的画像（A3.1）：显式行为沉淀，隐私红线 = 可查看 + 可一键清除 -->
    <template v-else-if="activeTab === 'taste'">
      <a-spin :spinning="tasteLoading">
        <div class="nx-taste-head">
          <span class="nx-lib-tag">画像仅来自你的显式行为（搜索/收藏/订阅），随时可清除</span>
          <a-popconfirm title="确定清除全部画像？" @confirm="onClearTaste">
            <a-button size="small" danger>清除画像</a-button>
          </a-popconfirm>
        </div>

        <template v-if="taste">
          <div v-if="taste.tags.length" class="nx-taste-section">
            <h3 class="nx-taste-title">偏好标签</h3>
            <div class="nx-taste-chips">
              <a-tag v-for="entry in taste.tags" :key="entry.tag" color="purple" class="nx-taste-chip">
                {{ entry.tag }} · {{ entry.weight }}
              </a-tag>
            </div>
          </div>
          <div v-if="taste.keywords.length" class="nx-taste-section">
            <h3 class="nx-taste-title">偏好关键词</h3>
            <div class="nx-taste-chips">
              <a-tag v-for="entry in taste.keywords" :key="entry.keyword" color="cyan" class="nx-taste-chip">
                {{ entry.keyword }} · {{ entry.weight }}
              </a-tag>
            </div>
          </div>
          <a-empty
            v-if="!taste.tags.length && !taste.keywords.length"
            description="画像还是空的：去搜索、收藏、订阅，画像会自动沉淀"
          />
        </template>
      </a-spin>
    </template>

    <!-- 我的帖子 / 我的收藏（原逻辑） -->
    <template v-else-if="activeTab !== 'library'">
      <ListState :loading="loading" :error="error" :empty="empty" @retry="load" />
      <div v-if="posts.length" class="nx-my-list">
        <post-result-card v-for="post in posts" :key="post.id" :post="post" />
      </div>
    </template>

    <!-- 跨源收藏夹 -->
    <template v-else>
      <div class="nx-lib-filter">
        <a-radio-group v-model:value="favType" button-style="solid" size="small" @change="load">
          <a-radio-button value="">全部</a-radio-button>
          <a-radio-button value="post">帖子</a-radio-button>
          <a-radio-button value="user">用户</a-radio-button>
          <a-radio-button value="web">网页</a-radio-button>
          <a-radio-button value="picture">图片</a-radio-button>
        </a-radio-group>
      </div>
      <ListState :loading="loading" :error="error" :empty="favEmpty" empty-text="去搜索页点亮星标，把喜欢的内容都收进来" @retry="load" />
      <div v-if="favorites.length" class="nx-lib-list">
        <div v-for="item in favorites" :key="item.id" class="nx-lib-item nx-fade-up">
          <img v-if="item.coverUrl" :src="item.coverUrl" class="nx-lib-cover" loading="lazy" referrerpolicy="no-referrer">
          <div class="nx-lib-info">
            <p class="nx-lib-title">{{ item.title }}</p>
            <p class="nx-lib-meta">
              <a-tag :color="`var(--nx-src-post)`">{{ TYPE_LABELS[item.contentType] || item.contentType }}</a-tag>
              <span v-for="tag in item.tags?.slice(0, 4)" :key="tag" class="nx-lib-tag">#{{ tag }}</span>
            </p>
          </div>
          <div class="nx-lib-actions">
            <a
              v-if="item.detailUrl?.startsWith('http')"
              :href="item.detailUrl"
              target="_blank"
              rel="noopener noreferrer"
            >查看</a>
            <a-button type="link" size="small" @click="onDeleteFavorite(item)">
              <delete-outlined />
            </a-button>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.nx-my-page {
  max-width: 800px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-my-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.nx-sub-add {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
}
.nx-lib-filter {
  margin-bottom: 16px;
}
.nx-lib-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.nx-lib-item {
  display: flex;
  align-items: center;
  gap: 12px;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 12px 16px;
}
.nx-sub-item {
  cursor: pointer;
}
.nx-sub-item:hover {
  box-shadow: var(--nx-shadow-hover);
}
.nx-sub-icon {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: rgba(120, 120, 140, 0.1);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  color: var(--nx-text-2);
}
.nx-lib-cover {
  width: 64px;
  height: 48px;
  object-fit: cover;
  border-radius: 8px;
  background: rgba(28, 32, 68, 0.04);
}
.nx-lib-info {
  flex: 1;
  min-width: 0;
}
.nx-lib-title {
  margin: 0;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-lib-meta {
  margin: 4px 0 0;
  display: flex;
  align-items: center;
  gap: 8px;
}
.nx-lib-tag {
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-lib-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.nx-taste-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.nx-taste-section {
  margin-bottom: 20px;
}
.nx-taste-title {
  font-size: 14px;
  font-weight: 600;
  margin: 0 0 8px;
}
.nx-taste-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.nx-taste-chip {
  font-size: 13px;
}
</style>
