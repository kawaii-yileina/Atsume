<script setup lang="ts">
// 登录页：账号密码 + GitHub OAuth 入口（居中卡片布局）
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { GithubOutlined } from '@ant-design/icons-vue'
import { message } from 'ant-design-vue'
import { login } from '../api/user'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const loading = ref(false)

const form = reactive({
  userAccount: '',
  userPassword: '',
})

async function onSubmit() {
  if (!form.userAccount || !form.userPassword) {
    message.warning('请输入账号和密码')
    return
  }
  loading.value = true
  try {
    const loginUser = await login({ ...form })
    auth.setLoginUser(loginUser)
    message.success('登录成功')
    // 路由守卫拦截时会带 redirect 参数：登录后回到原目标页
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } finally {
    loading.value = false
  }
}

/** GitHub OAuth：跳转 GitHub 授权页，回调后进入 OAuthRedirectView */
function onGithubLogin() {
  const clientId = import.meta.env.VITE_GITHUB_CLIENT_ID as string | undefined
  if (!clientId) {
    message.warning('未配置 GitHub 登录（VITE_GITHUB_CLIENT_ID）')
    return
  }
  const redirectUri = `${window.location.origin}/oauth/redirect`
  window.location.href =
    `https://github.com/login/oauth/authorize?client_id=${clientId}` +
    `&redirect_uri=${encodeURIComponent(redirectUri)}&scope=user:read`
}
</script>

<template>
  <div class="nx-auth-page">
    <div class="nx-auth-card nx-fade-up">
      <h2 class="nx-auth-title">登录 NexusSearch</h2>

      <a-form layout="vertical" @submit.prevent="onSubmit">
        <a-form-item label="账号">
          <a-input v-model:value="form.userAccount" placeholder="字母开头的账号" />
        </a-form-item>
        <a-form-item label="密码">
          <a-input-password v-model:value="form.userPassword" placeholder="8 位以上，含字母和数字" />
        </a-form-item>
        <a-button type="primary" html-type="submit" block :loading="loading">登录</a-button>
      </a-form>

      <a-divider>或</a-divider>

      <a-button block @click="onGithubLogin">
        <github-outlined /> 使用 GitHub 登录
      </a-button>

      <p class="nx-auth-footer">
        还没有账号？
        <router-link to="/register">立即注册</router-link>
      </p>
    </div>
  </div>
</template>

<style scoped>
.nx-auth-page {
  min-height: calc(100vh - 64px);
  display: grid;
  place-items: center;
  background: var(--nx-bg-page);
  padding: 24px 16px;
}
.nx-auth-card {
  width: 100%;
  max-width: 400px;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  box-shadow: var(--nx-shadow-hover);
  padding: 32px;
}
.nx-auth-title {
  text-align: center;
  margin: 0 0 24px;
}
.nx-auth-footer {
  text-align: center;
  color: var(--nx-text-3);
  margin: 16px 0 0;
}
</style>
