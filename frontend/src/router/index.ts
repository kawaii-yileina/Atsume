import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { useAuthDialogStore } from '../stores/authDialog'

/**
 * 路由表（PRD §10.1 页面清单）
 * 路由懒加载：视图组件按需加载，减小首屏体积
 */
const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'home', component: () => import('../views/HomeView.vue') },
    { path: '/search', name: 'search', component: () => import('../views/SearchView.vue') },
    // AI 智能体独立入口（与 /search 完全解耦）
    { path: '/agent', name: 'agent', component: () => import('../views/AgentView.vue') },
    { path: '/login', name: 'login', component: () => import('../views/LoginView.vue') },
    { path: '/register', redirect: { path: '/login', query: { register: '1' } } },
    { path: '/forgot-password', name: 'forgot-password', component: () => import('../views/ForgotPasswordView.vue') },
    // GitHub OAuth 回调中转页：解析 code 后调用后端完成登录
    { path: '/oauth/redirect', name: 'oauth', component: () => import('../views/OAuthRedirectView.vue') },
    { path: '/post/:id', name: 'post-detail', component: () => import('../views/PostDetailView.vue') },
    // 图集浏览页（A2.3）：query.url 指向专栏地址
    { path: '/gallery', name: 'gallery', component: () => import('../views/GalleryView.vue') },
    { path: '/work', name: 'work', component: () => import('../views/WorkDetailView.vue') },
    // 发掘页（A3.3）：口味画像驱动的候选内容流
    { path: '/discover', name: 'discover', component: () => import('../views/DiscoveryView.vue') },
    { path: '/post/write', name: 'post-write', component: () => import('../views/PostWriteView.vue') },
    // 脚本工坊（A4.1 P6）：AI 开发/修复数据源脚本
    { path: '/studio', name: 'studio', component: () => import('../views/ScriptStudioView.vue') },
    { path: '/user/:id', name: 'user-profile', component: () => import('../views/UserProfileView.vue') },
    { path: '/messages', name: 'messages', component: () => import('../views/MessagesView.vue') },
    { path: '/my', name: 'my', component: () => import('../views/MyView.vue') },
    { path: '/admin/post', name: 'admin-post', component: () => import('../views/admin/AdminPostView.vue') },
    { path: '/admin/user', name: 'admin-user', component: () => import('../views/admin/AdminUserView.vue') },
    { path: '/admin/datasource', name: 'admin-ds', component: () => import('../views/admin/AdminDataSourceView.vue') },
    // 审核台（A3.4）：发掘池管理 + 脚本健康记录
    { path: '/admin/audit', name: 'admin-audit', component: () => import('../views/admin/AdminAuditView.vue') },
    // 脚本审核台（A4.1 P6）：公开申请审核 + 脚本源禁用/启用
    { path: '/admin/script', name: 'admin-script', component: () => import('../views/admin/AdminScriptView.vue') },
    // 模型配置（A4.1 P6）：按角色配置 LLM 提供商/模型
    { path: '/admin/llm', name: 'admin-llm', component: () => import('../views/admin/AdminLlmView.vue') },
  ],
})

/**
 * 全局路由守卫（前后端双重拦截的前端侧）：
 * 1. /admin/** 仅管理员可进，未登录去登录页、非管理员去首页（后端 @AuthCheck 仍是最终防线）；
 * 2. /my、/discover、/post/write 需登录；
 * 3. 首次导航先 ensureLoaded 恢复登录态，避免刷新后守卫误判
 */
const LOGIN_REQUIRED = ['/my', '/discover', '/post/write', '/studio', '/messages']

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  const authDialog = useAuthDialogStore()
  await auth.ensureLoaded()
  const user = auth.loginUser

  if (to.path === '/login' || to.path === '/register') {
    if (user) return { path: '/' }
    const redirect = typeof to.query.redirect === 'string' ? to.query.redirect : ''
    if (to.path === '/register' || to.query.register === '1') {
      authDialog.showRegister(redirect)
    } else {
      authDialog.showLogin(redirect)
    }
    return { path: '/' }
  }

  if (to.path.startsWith('/admin')) {
    if (!user) {
      authDialog.showLogin(to.fullPath)
      return { path: '/' }
    }
    if (!auth.isAdmin()) return { path: '/' }
    return true
  }
  if (LOGIN_REQUIRED.some((prefix) => to.path.startsWith(prefix)) && !user) {
    authDialog.showLogin(to.fullPath)
    return { path: '/' }
  }
  return true
})

export default router
