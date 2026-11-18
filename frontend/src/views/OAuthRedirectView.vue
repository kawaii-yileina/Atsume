<script setup lang="ts">
// GitHub OAuth 回调中转页：解析 code → 后端换登录态 → 跳转首页
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { githubLogin } from '../api/user'
import { useAuthStore } from '../stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const status = ref<'loading' | 'success' | 'error'>('loading')
const statusText = ref('正在完成 GitHub 登录…')

onMounted(async () => {
  const code = typeof route.query.code === 'string' ? route.query.code : ''
  const state = typeof route.query.state === 'string' ? route.query.state : ''
  if (!code || !state) {
    status.value = 'error'
    statusText.value = '授权码缺失，请重新登录'
    return
  }
  try {
    const loginUser = await githubLogin(code, state)
    auth.setLoginUser(loginUser)
    status.value = 'success'
    statusText.value = '登录成功，正在跳转…'
    setTimeout(() => router.replace('/'), 600)
  } catch {
    status.value = 'error'
    statusText.value = 'GitHub 登录失败，请稍后重试'
    setTimeout(() => router.replace('/login'), 1200)
  }
})
</script>

<template>
  <div class="nx-oauth-page">
    <a-spin v-if="status === 'loading'" size="large" />
    <a-result
      v-else-if="status === 'success'"
      status="success"
      :title="statusText"
    />
    <a-result v-else status="error" :title="statusText" />
  </div>
</template>

<style scoped>
.nx-oauth-page {
  min-height: calc(100vh - 64px);
  display: grid;
  place-items: center;
}
</style>
