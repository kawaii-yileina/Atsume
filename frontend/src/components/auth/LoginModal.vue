<script setup lang="ts">
import { onUnmounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { GithubOutlined } from '@ant-design/icons-vue'
import { message } from 'ant-design-vue'
import { getGithubState, login, loginByEmail, sendEmailCode } from '../../api/user'
import { useAuthStore } from '../../stores/auth'

const props = defineProps<{
  open: boolean
  redirect?: string
}>()

const emit = defineEmits<{
  (e: 'update:open', open: boolean): void
  (e: 'register'): void
  (e: 'success'): void
}>()

const router = useRouter()
const auth = useAuthStore()
const loading = ref(false)
const mode = ref<'password' | 'email'>('password')
const form = reactive({ userAccount: '', userPassword: '' })
const emailForm = reactive({ email: '', emailCode: '' })
const emailLoading = ref(false)
const sendLoading = ref(false)
const countdown = ref(0)
let timer: number | undefined

function validEmail(value: string) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)
}

function close() {
  emit('update:open', false)
}

function finishLogin() {
  emit('update:open', false)
  emit('success')
  if (props.redirect) {
    router.push(props.redirect)
  }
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
    finishLogin()
  } finally {
    loading.value = false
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
    finishLogin()
  } finally {
    emailLoading.value = false
  }
}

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

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <a-modal
    :open="props.open"
    :footer="null"
    :title="null"
    :width="400"
    centered
    wrap-class-name="nx-login-modal"
    @cancel="close"
  >
    <div class="nx-login-head">
      <h2>登录 NexusSearch</h2>
      <nav class="nx-login-tabs" role="tablist" aria-label="登录方式">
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
    </div>

    <a-form v-if="mode === 'password'" class="nx-login-form" @submit.prevent="onSubmit">
      <a-input
        v-model:value="form.userAccount"
        size="large"
        placeholder="请输入账号"
        autocomplete="username"
      />
      <a-input-password
        v-model:value="form.userPassword"
        size="large"
        placeholder="请输入密码"
        autocomplete="current-password"
      />
      <a-button class="nx-login-submit" type="primary" html-type="submit" size="large" block :loading="loading">
        登录
      </a-button>
    </a-form>

    <a-form v-else class="nx-login-form" @submit.prevent="onEmailLogin">
      <a-input
        v-model:value="emailForm.email"
        size="large"
        placeholder="请输入注册邮箱"
        autocomplete="email"
      />
      <div class="nx-login-code">
        <a-input
          v-model:value="emailForm.emailCode"
          size="large"
          :maxlength="6"
          placeholder="6 位验证码"
          autocomplete="one-time-code"
        />
        <a-button
          class="nx-login-code-btn"
          size="large"
          :loading="sendLoading"
          :disabled="countdown > 0"
          @click="onSendLoginCode"
        >
          {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
        </a-button>
      </div>
      <a-button class="nx-login-submit" type="primary" html-type="submit" size="large" block :loading="emailLoading">
        登录
      </a-button>
    </a-form>

    <div class="nx-login-other"><span>其他登录方式</span></div>

    <a-button class="nx-login-github" block @click="onGithubLogin">
      <github-outlined /> 使用 GitHub 登录
    </a-button>

    <p class="nx-login-footer">
      还没有账号？
      <button type="button" @click="emit('register')">立即注册</button>
    </p>
  </a-modal>
</template>

<style scoped>
.nx-login-head h2 {
  margin: 0;
  color: #18191c;
  font-size: 22px;
  font-weight: 600;
}
.nx-login-tabs {
  display: flex;
  gap: 30px;
  margin-top: 20px;
  border-bottom: 1px solid #e3e5e7;
}
.nx-login-tabs button {
  padding: 0 1px 10px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: #61666d;
  cursor: pointer;
  font-size: 14px;
}
.nx-login-tabs button.is-active {
  border-bottom-color: #00aeec;
  color: #00aeec;
  font-weight: 500;
}
.nx-login-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 22px;
}
.nx-login-form :deep(.ant-input),
.nx-login-form :deep(.ant-input-affix-wrapper) {
  height: 42px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  font-size: 14px;
  box-shadow: none;
}
.nx-login-form :deep(.ant-input-affix-wrapper) {
  padding: 0 12px;
}
.nx-login-form :deep(.ant-input-affix-wrapper .ant-input) {
  height: auto;
  border: 0;
  box-shadow: none;
}
.nx-login-form :deep(.ant-input-affix-wrapper-focused),
.nx-login-form :deep(.ant-input:focus) {
  border-color: #00aeec;
  box-shadow: 0 0 0 2px rgba(0, 174, 236, 0.12);
}
.nx-login-form :deep(input::placeholder) {
  color: #9499a0;
}
.nx-login-code {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 112px;
  gap: 10px;
}
.nx-login-code-btn {
  height: 42px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  color: #18191c;
  font-size: 13px;
}
.nx-login-code-btn:hover {
  border-color: #00aeec;
  color: #00aeec;
}
.nx-login-submit {
  height: 42px;
  margin-top: 2px;
  border-color: #00aeec;
  border-radius: 6px;
  background: #00aeec;
  font-size: 15px;
  box-shadow: none;
}
.nx-login-submit:hover,
.nx-login-submit:focus {
  border-color: #33beef;
  background: #33beef;
}
.nx-login-other {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 26px 0 14px;
  color: #9499a0;
  font-size: 12px;
}
.nx-login-other::before,
.nx-login-other::after {
  height: 1px;
  flex: 1;
  background: #e3e5e7;
  content: '';
}
.nx-login-github {
  height: 40px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  color: #18191c;
}
.nx-login-github:hover {
  border-color: #00aeec;
  color: #00aeec;
}
.nx-login-footer {
  margin: 20px 0 0;
  color: #9499a0;
  font-size: 13px;
  text-align: center;
}
.nx-login-footer button {
  padding: 0;
  border: 0;
  background: transparent;
  color: #00aeec;
  cursor: pointer;
  font: inherit;
}
.nx-login-footer button:hover {
  color: #33beef;
}
:global(.nx-login-modal .ant-modal-content) {
  border-radius: 10px;
  background: #fff;
  padding: 28px 30px 24px;
}
:global(.nx-login-modal .ant-modal-close) {
  top: 18px;
  right: 18px;
  color: #9499a0;
}
</style>
