<script setup lang="ts">
// 登录页：账号密码登录 + 邮箱验证码登录 + GitHub OAuth 入口
import { onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { GithubOutlined } from '@ant-design/icons-vue'
import { message } from 'ant-design-vue'
import { getGithubState, login, loginByEmail, sendEmailCode } from '../api/user'
import RegisterModal from '../components/auth/RegisterModal.vue'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const loading = ref(false)
const mode = ref<'password' | 'email'>('password')
const registerVisible = ref(route.query.register === '1')

watch(
  () => route.query.register,
  (value) => {
    registerVisible.value = value === '1'
  },
)

function setRegisterQuery(open: boolean) {
  const query = { ...route.query }
  if (open) {
    query.register = '1'
  } else {
    delete query.register
  }
  router.replace({ path: route.path, query })
}

function openRegister() {
  registerVisible.value = true
  setRegisterQuery(true)
}

function onRegisterOpenChange(open: boolean) {
  registerVisible.value = open
  setRegisterQuery(open)
}

function onRegistered(userAccount: string) {
  mode.value = 'password'
  form.userAccount = userAccount
}

const form = reactive({
  userAccount: '',
  userPassword: '',
})

const emailForm = reactive({
  email: '',
  emailCode: '',
})
const emailLoading = ref(false)
const sendLoading = ref(false)
const countdown = ref(0)
let timer: number | undefined

function validEmail(value: string) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)
}

async function onSendLoginCode() {
  const email = emailForm.email.trim()
  if (!validEmail(email)) {
    message.warning('请输入正确的邮箱')
    return
  }
  sendLoading.value = true
  try {
    await sendEmailCode({ email, purpose: 'LOGIN' })
    message.success('验证码已发送')
    countdown.value = 60
    if (timer) window.clearInterval(timer)
    timer = window.setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0 && timer) {
        window.clearInterval(timer)
        timer = undefined
      }
    }, 1000)
  } finally {
    sendLoading.value = false
  }
}

async function onEmailLogin() {
  if (!validEmail(emailForm.email.trim()) || !emailForm.emailCode.trim()) {
    message.warning('请输入邮箱和验证码')
    return
  }
  emailLoading.value = true
  try {
    const loginUser = await loginByEmail({
      email: emailForm.email.trim(),
      emailCode: emailForm.emailCode.trim(),
    })
    auth.setLoginUser(loginUser)
    message.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } finally {
    emailLoading.value = false
  }
}

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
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
    // 路由守卫跳转时带 redirect，登录后回到原目标页
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } finally {
    loading.value = false
  }
}

/** GitHub OAuth：跳转 GitHub 授权页，回调后交给 OAuthRedirectView */
async function onGithubLogin() {
  const clientId = import.meta.env.VITE_GITHUB_CLIENT_ID as string | undefined
  if (!clientId) {
    message.warning('未配置 GitHub 登录（VITE_GITHUB_CLIENT_ID）')
    return
  }
  try {
    const state = await getGithubState()
    const redirectUri = `${window.location.origin}/oauth/redirect`
    window.location.href =
      `https://github.com/login/oauth/authorize?client_id=${clientId}` +
      `&redirect_uri=${encodeURIComponent(redirectUri)}&scope=user:read&state=${encodeURIComponent(state)}`
  } catch {
    message.error('GitHub 登录初始化失败，请重试')
  }
}
</script>

<template>
  <div class="nx-auth-page">
    <div class="nx-auth-card nx-fade-up">
      <h2 class="nx-auth-title">登录 NexusSearch</h2>

      <nav class="nx-auth-tabs" role="tablist" aria-label="登录方式">
        <button
          type="button"
          role="tab"
          :aria-selected="mode === 'password'"
          :class="{ 'is-active': mode === 'password' }"
          @click="mode = 'password'"
        >
          密码登录
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="mode === 'email'"
          :class="{ 'is-active': mode === 'email' }"
          @click="mode = 'email'"
        >
          验证码登录
        </button>
      </nav>

      <a-form v-if="mode === 'password'" class="nx-auth-form" @submit.prevent="onSubmit">
        <a-input
          v-model:value="form.userAccount"
          class="nx-auth-input"
          size="large"
          placeholder="请输入账号"
          autocomplete="username"
        />
        <a-input-password
          v-model:value="form.userPassword"
          class="nx-auth-input"
          size="large"
          placeholder="请输入密码"
          autocomplete="current-password"
        />
        <a-button
          class="nx-auth-submit"
          type="primary"
          html-type="submit"
          size="large"
          block
          :loading="loading"
        >
          登录
        </a-button>
      </a-form>

      <a-form v-else class="nx-auth-form" @submit.prevent="onEmailLogin">
        <a-input
          v-model:value="emailForm.email"
          class="nx-auth-input"
          size="large"
          placeholder="请输入注册邮箱"
          autocomplete="email"
        />
        <div class="nx-code-row">
          <a-input
            v-model:value="emailForm.emailCode"
            class="nx-auth-input"
            size="large"
            :maxlength="6"
            placeholder="6 位验证码"
            autocomplete="one-time-code"
          />
          <a-button
            class="nx-code-button"
            size="large"
            :loading="sendLoading"
            :disabled="countdown > 0"
            @click="onSendLoginCode"
          >
            {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
          </a-button>
        </div>
        <a-button
          class="nx-auth-submit"
          type="primary"
          html-type="submit"
          size="large"
          block
          :loading="emailLoading"
        >
          登录
        </a-button>
      </a-form>

      <div class="nx-auth-other">
        <span>其他登录方式</span>
      </div>

      <a-button class="nx-auth-github" block @click="onGithubLogin">
        <github-outlined /> 使用 GitHub 登录
      </a-button>

      <p class="nx-auth-footer">
        还没有账号？
        <button type="button" class="nx-auth-link" @click="openRegister">立即注册</button>
        <span class="nx-auth-dot">·</span>
        <router-link to="/forgot-password" class="nx-auth-link">忘记密码</router-link>
      </p>
    </div>

    <RegisterModal
      :open="registerVisible"
      @update:open="onRegisterOpenChange"
      @success="onRegistered"
    />
  </div>
</template>

<style scoped>
.nx-auth-page {
  min-height: calc(100vh - 60px);
  display: grid;
  place-items: center;
  padding: 32px 16px;
  background: #f1f2f3;
}
.nx-auth-card {
  width: 100%;
  max-width: 400px;
  padding: 30px 32px 26px;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.08);
}
.nx-auth-title {
  margin: 0;
  color: #18191c;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.4;
}
.nx-auth-tabs {
  display: flex;
  gap: 30px;
  margin-top: 20px;
  border-bottom: 1px solid #e3e5e7;
}
.nx-auth-tabs button {
  padding: 0 1px 10px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: #61666d;
  cursor: pointer;
  font-size: 14px;
}
.nx-auth-tabs button.is-active {
  border-bottom-color: #00aeec;
  color: #00aeec;
  font-weight: 500;
}
.nx-auth-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 22px;
}
.nx-auth-form :deep(.ant-input),
.nx-auth-form :deep(.ant-input-affix-wrapper) {
  height: 42px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  font-size: 14px;
  box-shadow: none;
}
.nx-auth-form :deep(.ant-input-affix-wrapper) {
  padding: 0 12px;
}
.nx-auth-form :deep(.ant-input-affix-wrapper .ant-input) {
  height: auto;
  border: 0;
  box-shadow: none;
}
.nx-auth-form :deep(.ant-input-affix-wrapper-focused),
.nx-auth-form :deep(.ant-input:focus) {
  border-color: #00aeec;
  box-shadow: 0 0 0 2px rgba(0, 174, 236, 0.12);
}
.nx-auth-form :deep(input) {
  font-size: 14px;
}
.nx-auth-form :deep(input::placeholder) {
  color: #9499a0;
}
.nx-auth-submit {
  height: 42px;
  margin-top: 2px;
  border-color: #00aeec;
  border-radius: 6px;
  background: #00aeec;
  font-size: 15px;
  box-shadow: none;
}
.nx-auth-submit:hover,
.nx-auth-submit:focus {
  border-color: #33beef;
  background: #33beef;
}
.nx-code-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 112px;
  gap: 10px;
}
.nx-code-button {
  height: 42px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  color: #18191c;
  font-size: 13px;
}
.nx-code-button:hover {
  border-color: #00aeec;
  color: #00aeec;
}
.nx-auth-other {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 26px 0 14px;
  color: #9499a0;
  font-size: 12px;
}
.nx-auth-other::before,
.nx-auth-other::after {
  height: 1px;
  flex: 1;
  background: #e3e5e7;
  content: '';
}
.nx-auth-github {
  height: 40px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  color: #18191c;
}
.nx-auth-github:hover {
  border-color: #00aeec;
  color: #00aeec;
}
.nx-auth-footer {
  margin: 20px 0 0;
  color: #9499a0;
  font-size: 13px;
  text-align: center;
}
.nx-auth-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: #00aeec;
  cursor: pointer;
  font: inherit;
  text-decoration: none;
}
.nx-auth-link:hover {
  color: #33beef;
}
.nx-auth-dot {
  margin: 0 7px;
  color: #c9ccd0;
}
</style>
