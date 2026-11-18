<script setup lang="ts">
import { onUnmounted, reactive, ref } from 'vue'
import { message } from 'ant-design-vue'
import { register, sendEmailCode } from '../../api/user'

const props = defineProps<{ open: boolean }>()
const emit = defineEmits<{
  (e: 'update:open', open: boolean): void
  (e: 'success', userAccount: string): void
  (e: 'login'): void
}>()

const loading = ref(false)
const sendLoading = ref(false)
const countdown = ref(0)
let timer: number | undefined

const form = reactive({
  userAccount: '',
  userPassword: '',
  checkPassword: '',
  email: '',
  emailCode: '',
})

function validEmail(value: string) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)
}

function close() {
  emit('update:open', false)
}

async function onSendCode() {
  const email = form.email.trim()
  if (!validEmail(email)) {
    message.warning('请输入正确的邮箱')
    return
  }
  sendLoading.value = true
  try {
    await sendEmailCode({ email, purpose: 'REGISTER' })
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
  if (!form.userAccount || form.userPassword.length < 8) {
    message.warning('账号必填，密码至少 8 位且包含字母和数字')
    return
  }
  if (form.userPassword !== form.checkPassword) {
    message.warning('两次输入的密码不一致')
    return
  }
  if (!validEmail(form.email.trim())) {
    message.warning('请输入正确的邮箱')
    return
  }
  if (!form.emailCode.trim()) {
    message.warning('请输入邮箱验证码')
    return
  }
  loading.value = true
  try {
    await register({ ...form, email: form.email.trim() })
    message.success('注册成功，请登录')
    emit('success', form.userAccount)
  } finally {
    loading.value = false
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
    :width="440"
    centered
    wrap-class-name="nx-register-modal"
    @cancel="close"
  >
    <div class="nx-register-head">
      <h2>注册 NexusSearch</h2>
    </div>

    <a-form class="nx-register-form" @submit.prevent="onSubmit">
      <a-input
        v-model:value="form.userAccount"
        size="large"
        placeholder="请输入账号"
        autocomplete="username"
      />
      <a-input
        v-model:value="form.email"
        size="large"
        placeholder="请输入邮箱"
        autocomplete="email"
      />
      <div class="nx-register-code">
        <a-input
          v-model:value="form.emailCode"
          size="large"
          :maxlength="6"
          placeholder="邮箱验证码"
          autocomplete="one-time-code"
        />
        <a-button
          class="nx-register-code-btn"
          size="large"
          :loading="sendLoading"
          :disabled="countdown > 0"
          @click="onSendCode"
        >
          {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
        </a-button>
      </div>
      <a-input-password
        v-model:value="form.userPassword"
        size="large"
        placeholder="设置密码（至少 8 位）"
        autocomplete="new-password"
      />
      <a-input-password
        v-model:value="form.checkPassword"
        size="large"
        placeholder="确认密码"
        autocomplete="new-password"
      />
      <a-button class="nx-register-submit" type="primary" html-type="submit" size="large" block :loading="loading">
        注册
      </a-button>
    </a-form>

    <p class="nx-register-footer">
      已有账号？
      <button type="button" @click="emit('login')">直接登录</button>
    </p>
  </a-modal>
</template>

<style scoped>
.nx-register-head h2 {
  margin: 0;
  color: #18191c;
  font-size: 22px;
  font-weight: 600;
}
.nx-register-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 22px;
}
.nx-register-form :deep(.ant-input),
.nx-register-form :deep(.ant-input-affix-wrapper) {
  height: 42px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  font-size: 14px;
  box-shadow: none;
}
.nx-register-form :deep(.ant-input-affix-wrapper) {
  padding: 0 12px;
}
.nx-register-form :deep(.ant-input-affix-wrapper .ant-input) {
  height: auto;
  border: 0;
  box-shadow: none;
}
.nx-register-form :deep(.ant-input-affix-wrapper-focused),
.nx-register-form :deep(.ant-input:focus) {
  border-color: #00aeec;
  box-shadow: 0 0 0 2px rgba(0, 174, 236, 0.12);
}
.nx-register-form :deep(input::placeholder) {
  color: #9499a0;
}
.nx-register-code {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 112px;
  gap: 10px;
}
.nx-register-code-btn {
  height: 42px;
  border-color: #ccd0d7;
  border-radius: 6px;
  background: #fff;
  color: #18191c;
  font-size: 13px;
}
.nx-register-code-btn:hover {
  border-color: #00aeec;
  color: #00aeec;
}
.nx-register-submit {
  height: 42px;
  margin-top: 2px;
  border-color: #00aeec;
  border-radius: 6px;
  background: #00aeec;
  font-size: 15px;
  box-shadow: none;
}
.nx-register-submit:hover,
.nx-register-submit:focus {
  border-color: #33beef;
  background: #33beef;
}
.nx-register-footer {
  margin: 18px 0 0;
  color: #9499a0;
  font-size: 13px;
  text-align: center;
}
.nx-register-footer button {
  padding: 0;
  border: 0;
  background: transparent;
  color: #00aeec;
  cursor: pointer;
  font-size: 13px;
}
.nx-register-footer button:hover {
  color: #33beef;
}
:global(.nx-register-modal .ant-modal-content) {
  border-radius: 10px;
  background: #fff;
  padding: 28px 30px 24px;
}
:global(.nx-register-modal .ant-modal-close) {
  top: 18px;
  right: 18px;
  color: #9499a0;
}
</style>
