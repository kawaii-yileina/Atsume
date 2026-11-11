<script setup lang="ts">
// 全局报头（PLATE）：纸面吸顶 + 底部重线，宋体字标，等宽导航
// 搜索态内嵌一条"划线式"检索框（非胶囊），与图录气质一致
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

/** 报头检索框输入值：本地 ref（修复：computed 只读 setter 导致输入框无法改词、永远搜旧词） */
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
  // 登录态由路由守卫统一 ensureLoaded；此处只订阅变化刷新红点，避免重复请求 /user/current
  refreshUnread()
  unreadTimer = window.setInterval(refreshUnread, 60_000)
})

onUnmounted(() => {
  if (unreadTimer) window.clearInterval(unreadTimer)
})

/** 报头检索回车：统一走 URL 回写，不自行发请求 */
function onNavSearch() {
  const keyword = navKeywordInput.value.trim()
  if (!keyword) return
  pushSearchState((path) => router.replace(path), { keyword, type: '', page: 1, sources: [], title: '' })
}

async function onLogout() {
  await auth.logout()
  message.success('已退出登录')
  router.push('/')
}
</script>

<template>
  <header class="nx-masthead">
    <div class="nx-masthead-inner">
      <router-link to="/" class="nx-brand">
        <span class="nx-brand-mark">N</span>
        <span class="nx-brand-text">NexusSearch</span>
        <span class="nx-brand-tag nx-num">CATALOG</span>
      </router-link>

      <form v-if="isResultPage" class="nx-masthead-search" @submit.prevent="onNavSearch">
        <input
          v-model="navKeywordInput"
          class="nx-masthead-input"
          type="text"
          placeholder="检索帖子 / 用户 / 图片 / 网页"
          aria-label="聚合检索"
        />
        <button class="nx-masthead-search-btn" type="submit" aria-label="搜索">
          <search-outlined />
        </button>
      </form>

      <nav class="nx-masthead-nav">
        <template v-if="auth.loginUser">
          <router-link :to="`/agent`" class="nx-nav-link">AI 助手</router-link>
          <router-link :to="`/discover`" class="nx-nav-link">发掘</router-link>
          <router-link :to="`/studio`" class="nx-nav-link">脚本工坊</router-link>
          <router-link :to="`/post/write`" class="nx-nav-link">发帖</router-link>
          <router-link v-if="auth.isAdmin()" to="/admin/script" class="nx-nav-link">脚本审核</router-link>
          <router-link v-if="auth.isAdmin()" to="/admin/llm" class="nx-nav-link">模型配置</router-link>
          <router-link v-if="auth.isAdmin()" to="/admin/audit" class="nx-nav-link">审核台</router-link>
          <router-link v-if="auth.isAdmin()" to="/admin/post" class="nx-nav-link">后台</router-link>
          <a-dropdown>
            <span class="nx-user-chip">
              <a-avatar :size="24" shape="square" :src="auth.loginUser.userAvatar">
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
      </nav>
    </div>
  </header>
</template>

<style scoped>
.nx-masthead {
  position: sticky;
  top: 0;
  z-index: 100;
  background: var(--nx-paper);
  border-bottom: 1px solid var(--nx-ink);
}
.nx-masthead-inner {
  max-width: 1200px;
  margin: 0 auto;
  height: 60px;
  display: flex;
  align-items: center;
  gap: 28px;
  padding: 0 20px;
}
.nx-brand {
  display: flex;
  align-items: center;
  gap: 9px;
  text-decoration: none;
  flex-shrink: 0;
}
.nx-brand-mark {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  background: var(--nx-seal);
  color: var(--nx-text-inverse);
  font-family: var(--nx-font-display);
  font-weight: 700;
  font-size: 14px;
  line-height: 1;
  border-radius: var(--nx-radius-xs);
}
.nx-brand-text {
  font-family: var(--nx-font-display);
  font-size: 19px;
  font-weight: 700;
  color: var(--nx-ink);
  letter-spacing: 0.01em;
}
.nx-brand-tag {
  font-size: 9px;
  letter-spacing: 0.22em;
  color: var(--nx-ink-3);
  border: 1px solid var(--nx-rule);
  padding: 2px 5px;
  transform: translateY(-1px);
}
.nx-masthead-search {
  flex: 1;
  max-width: 460px;
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid var(--nx-rule-strong);
  padding-bottom: 5px;
}
.nx-masthead-input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  font-family: var(--nx-font);
  font-size: 14px;
  color: var(--nx-ink);
}
.nx-masthead-input::placeholder {
  color: var(--nx-ink-3);
}
.nx-masthead-search-btn {
  border: none;
  background: transparent;
  color: var(--nx-ink-2);
  cursor: pointer;
  display: flex;
  align-items: center;
  padding: 0;
  transition: color 120ms ease;
}
.nx-masthead-search-btn:hover {
  color: var(--nx-seal);
}
.nx-masthead-nav {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 20px;
}
.nx-nav-link {
  position: relative;
  font-size: 13px;
  color: var(--nx-ink-2);
  text-decoration: none;
  letter-spacing: 0.02em;
  transition: color 120ms ease;
}
.nx-nav-link::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -5px;
  height: 1px;
  background: var(--nx-seal);
  transform: scaleX(0);
  transform-origin: left;
  transition: transform 220ms var(--nx-ease);
}
.nx-nav-link:hover {
  color: var(--nx-seal);
}
.nx-nav-link:hover::after {
  transform: scaleX(1);
}
.nx-user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--nx-ink);
  font-size: 13px;
  cursor: pointer;
}
.nx-register-btn {
  background: var(--nx-seal);
  color: var(--nx-text-inverse);
  padding: 6px 16px;
  font-size: 13px;
  text-decoration: none;
  border-radius: var(--nx-radius-sm);
  transition: background 120ms ease, transform 160ms var(--nx-ease), box-shadow 160ms var(--nx-ease);
}
.nx-register-btn:hover {
  background: var(--nx-seal-deep);
  color: var(--nx-text-inverse);
  transform: translateY(-1px);
  box-shadow: 0 6px 16px rgba(192, 57, 43, 0.24);
}
@media (max-width: 720px) {
  .nx-masthead-inner {
    gap: 14px;
  }
  .nx-brand-tag {
    display: none;
  }
}
</style>
