<script setup lang="ts">
// 全局导航：深色吸顶（--nx-bg-dark），内嵌缩小版搜索框，登录态右侧
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { GithubOutlined, SearchOutlined, UserOutlined } from '@ant-design/icons-vue'
import { useAuthStore } from '../stores/auth'
import { pushSearchState } from '../composables/useSearchState'
import { getUnreadCount } from '../api/subscription'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

/** 订阅未读数（个人中心菜单红点，A2.4） */
const subUnread = ref(0)
let unreadTimer: number | undefined

async function refreshUnread() {
  if (!auth.loginUser) {
    subUnread.value = 0
    return
  }
  try {
    subUnread.value = await getUnreadCount()
  } catch {
    // 静默失败：红点不阻塞导航
  }
}

watch(
  () => auth.loginUser,
  () => refreshUnread(),
)

/** 导航框输入值：本地 ref（修复：computed 只读 setter 导致输入框无法改词、永远搜旧词） */
const navKeywordInput = ref('')

// URL 变化（前进/后退/切页）时同步输入框显示
watch(
  () => route.query.q,
  (q) => {
    navKeywordInput.value = typeof q === 'string' ? q : ''
  },
  { immediate: true },
)

const isResultPage = computed(() => route.name === 'search')

onMounted(() => {
  // 刷新后恢复登录态
  auth.ensureLoaded()
  // 订阅红点：首查 + 60s 轮询（后端 3h 才 diff 一次，前端轻量轮询足够）
  refreshUnread()
  unreadTimer = window.setInterval(refreshUnread, 60_000)
})

onUnmounted(() => {
  if (unreadTimer) window.clearInterval(unreadTimer)
})

/** 导航框回车：统一走 URL 回写，不自行发请求 */
function onNavSearch() {
  const keyword = navKeywordInput.value.trim()
  if (!keyword) return
  pushSearchState((path) => router.replace(path), { keyword, type: '', page: 1 })
}

async function onLogout() {
  await auth.logout()
  message.success('已退出登录')
  router.push('/')
}
</script>

<template>
  <a-layout-header class="nx-navbar">
    <div class="nx-navbar-inner">
      <router-link to="/" class="nx-logo">
        <span class="nx-logo-mark">N</span>
        <span class="nx-logo-text">NexusSearch</span>
      </router-link>

      <div v-if="isResultPage" class="nx-nav-search">
        <a-input
          v-model:value="navKeywordInput"
          placeholder="搜索帖子 / 用户 / 图片 / 网页"
          allow-clear
          @press-enter="onNavSearch"
        >
          <template #suffix>
            <search-outlined style="color: var(--nx-text-3)" @click="onNavSearch" />
          </template>
        </a-input>
      </div>

      <div class="nx-nav-actions">
        <template v-if="auth.loginUser">
          <router-link :to="`/agent`" class="nx-nav-link">AI 助手</router-link>
          <router-link :to="`/discover`" class="nx-nav-link">发掘</router-link>
          <router-link :to="`/post/write`" class="nx-nav-link">发帖</router-link>
          <router-link v-if="auth.isAdmin()" to="/admin/audit" class="nx-nav-link">审核台</router-link>
          <router-link v-if="auth.isAdmin()" to="/admin/post" class="nx-nav-link">后台</router-link>
          <a-dropdown>
            <span class="nx-user-chip">
              <a-avatar :size="26" :src="auth.loginUser.userAvatar">
                <template #icon><user-outlined /></template>
              </a-avatar>
              {{ auth.loginUser.userName || auth.loginUser.userAccount }}
            </span>
            <template #overlay>
              <a-menu>
                <a-menu-item key="agent">
                  <router-link to="/agent">AI 助手</router-link>
                </a-menu-item>
                <a-menu-item key="my">
                  <router-link to="/my" class="nx-my-link">
                    个人中心
                    <a-badge v-if="subUnread > 0" :count="subUnread" size="small" :offset="[2, -6]" />
                  </router-link>
                </a-menu-item>
                <a-menu-item key="logout" @click="onLogout">退出登录</a-menu-item>
              </a-menu>
            </template>
          </a-dropdown>
        </template>
        <template v-else>
          <router-link to="/login" class="nx-nav-link">
            <github-outlined /> 登录
          </router-link>
          <router-link to="/register" class="nx-register-btn">注册</router-link>
        </template>
      </div>
    </div>
  </a-layout-header>
</template>

<style scoped>
.nx-navbar {
  position: sticky;
  top: 0;
  z-index: 100;
  background: var(--nx-bg-dark);
  height: 64px;
  padding: 0;
}
.nx-navbar-inner {
  max-width: 1200px;
  margin: 0 auto;
  height: 100%;
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 0 16px;
}
.nx-logo {
  display: flex;
  align-items: center;
  gap: 8px;
  text-decoration: none;
}
.nx-logo-mark {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: var(--nx-gradient);
  color: var(--nx-text-inverse);
  font-weight: 700;
  display: grid;
  place-items: center;
}
.nx-logo-text {
  color: var(--nx-text-inverse);
  font-weight: 600;
  letter-spacing: 0.5px;
}
.nx-nav-search {
  flex: 1;
  max-width: 520px;
}
.nx-nav-search :deep(.ant-input-affix-wrapper) {
  border-radius: var(--nx-radius-pill);
  background: var(--nx-bg-dark-2);
  border-color: transparent;
  color: var(--nx-text-inverse);
}
.nx-nav-search :deep(.ant-input) {
  background: transparent;
  color: var(--nx-text-inverse);
}
.nx-nav-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 16px;
}
.nx-nav-link {
  color: rgba(255, 255, 255, 0.85);
  text-decoration: none;
}
.nx-nav-link:hover {
  color: var(--nx-text-inverse);
}
.nx-user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--nx-text-inverse);
  cursor: pointer;
}
.nx-register-btn {
  background: var(--nx-gradient);
  color: var(--nx-text-inverse);
  padding: 5px 16px;
  border-radius: 8px;
  text-decoration: none;
}
</style>
