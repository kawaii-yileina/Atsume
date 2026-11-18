<script setup lang="ts">
import { onUnmounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { resetPassword, sendEmailCode } from '../api/user'

const router = useRouter()
const loading = ref(false)
const sendLoading = ref(false)
const countdown = ref(0)
let timer: number | undefined

const form = reactive({
  email: '',
  emailCode: '',
  userPassword: '',
  checkPassword: '',
})

function validEmail(value: string) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)
}

async function onSendCode() {
  const email = form.email.trim()
  if (!validEmail(email)) {
    message.warning('请输入正确的邮箱')
    return
  }
  sendLoading.value = true
  try {
    await sendEmailCode({ email, purpose: 'RESET' })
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
  if (!validEmail(form.email.trim())) {
    message.warning('请输入正确的邮箱')
    return
  }
  if (!form.emailCode.trim()) {
    message.warning('请输入邮箱验证码')
    return
  }
  if (form.userPassword.length < 8) {
    message.warning('密码至少 8 位并包含字母和数字')
    return
  }
  if (form.userPassword !== form.checkPassword) {
    message.warning('两次输入的密码不一致')
    return
  }
  loading.value = true
  try {
    await resetPassword({
      email: form.email.trim(),
      emailCode: form.emailCode.trim(),
      userPassword: form.userPassword,
      checkPassword: form.checkPassword,
    })
    message.success('密码已重置，请重新登录')
    router.push('/login')
  } finally {
    loading.value = false
  }
}

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="nx-auth-page">
    <div class="nx-auth-card nx-fade-up">
      <h2 class="nx-auth-title">重置密码</h2>
      <a-form layout="vertical" @submit.prevent="onSubmit">
        <a-form-item label="邮箱">
          <a-input v-model:value="form.email" placeholder="注册邮箱" />
        </a-form-item>
        <a-form-item label="验证码">
          <div class="nx-code-row">
            <a-input v-model:value="form.emailCode" :maxlength="6" placeholder="6 位验证码" />
            <a-button :loading="sendLoading" :disabled="countdown > 0" @click="onSendCode">
              {{ countdown > 0 ? `${countdown}s` : '发送验证码' }}
            </a-button>
          </div>
        </a-form-item>
        <a-form-item label="新密码">
          <a-input-password v-model:value="form.userPassword" placeholder="8 位以上，须同时包含字母和数字" />
        </a-form-item>
        <a-form-item label="确认密码">
          <a-input-password v-model:value="form.checkPassword" placeholder="再次输入新密码" />
        </a-form-item>
        <a-button type="primary" html-type="submit" block :loading="loading">重置密码</a-button>
      </a-form>
      <p class="nx-auth-footer">
        想起来了？
        <router-link to="/login" class="nx-auth-link">返回登录</router-link>
      </p>
    </div>
  </div>
</template>

<style scoped>
.nx-auth-page {
  min-height: calc(100vh - 64px);
  display: grid;
  place-items: center;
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
.nx-auth-link {
  color: var(--nx-seal);
  text-decoration: none;
  border-bottom: 1px solid color-mix(in srgb, var(--nx-seal) 45%, transparent);
  transition: color 120ms ease, border-color 120ms ease;
}
.nx-auth-link:hover {
  color: var(--nx-seal-deep);
  border-bottom-color: var(--nx-seal-deep);
}
.nx-code-row {
  display: flex;
  gap: 8px;
}
</style>
