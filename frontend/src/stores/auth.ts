import { defineStore } from 'pinia'
import { ref } from 'vue'
import { getCurrentUser, logout as logoutApi, type LoginUserVO } from '../api/user'

/**
 * 登录态 store：应用唯一登录态来源
 * 变更必须通过 setLoginUser / logout，组件不得自行读写 Session 语义
 */
export const useAuthStore = defineStore('auth', () => {
  const loginUser = ref<LoginUserVO | null>(null)
  const loaded = ref(false)

  /** 拉取当前登录态（路由守卫/页面初始化时调用，应用内仅一次缓存结果） */
  async function ensureLoaded() {
    if (loaded.value) return loginUser.value
    try {
      loginUser.value = await getCurrentUser()
    } catch {
      loginUser.value = null
    } finally {
      loaded.value = true
    }
    return loginUser.value
  }

  function setLoginUser(user: LoginUserVO | null) {
    loginUser.value = user
    loaded.value = true
  }

  async function logout() {
    await logoutApi()
    loginUser.value = null
  }

  const isAdmin = () => loginUser.value?.userRole === 'admin'

  return { loginUser, loaded, ensureLoaded, setLoginUser, logout, isAdmin }
})
