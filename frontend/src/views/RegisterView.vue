<script setup lang="ts">
// 注册页：账号 + 密码 + 确认密码
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { register } from '../api/user'

const router = useRouter()
const loading = ref(false)

const form = reactive({
  userAccount: '',
  userPassword: '',
  checkPassword: '',
})

async function onSubmit() {
  if (!form.userAccount || form.userPassword.length < 8) {
    message.warning('账号必填，密码至少 8 位且包含字母和数字')
    return
  }
  if (form.userPassword !== form.checkPassword) {
    message.warning('两次输入的密码不一致')
    return
  }
  loading.value = true
  try {
    await register({ ...form })
    message.success('注册成功，请登录')
    router.push('/login')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="nx-auth-page">
    <div class="nx-auth-card nx-fade-up">
      <h2 class="nx-auth-title">注册 NexusSearch</h2>
      <a-form layout="vertical" @submit.prevent="onSubmit">
        <a-form-item label="账号">
          <a-input v-model:value="form.userAccount" placeholder="字母开头，4~32 位字母数字下划线" />
        </a-form-item>
        <a-form-item label="密码">
          <a-input-password v-model:value="form.userPassword" placeholder="8 位以上，须同时包含字母和数字" />
        </a-form-item>
        <a-form-item label="确认密码">
          <a-input-password v-model:value="form.checkPassword" placeholder="再次输入密码" />
        </a-form-item>
        <a-button type="primary" html-type="submit" block :loading="loading">注册</a-button>
      </a-form>
      <p class="nx-auth-footer">
        已有账号？
        <router-link to="/login">直接登录</router-link>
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
</style>
