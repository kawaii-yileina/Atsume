import { defineStore } from 'pinia'
import { ref } from 'vue'

export type AuthDialogMode = 'login' | 'register'

export const useAuthDialogStore = defineStore('authDialog', () => {
  const open = ref(false)
  const mode = ref<AuthDialogMode>('login')
  const redirect = ref('')

  function showLogin(redirectPath = '') {
    mode.value = 'login'
    redirect.value = redirectPath
    open.value = true
  }

  function showRegister(redirectPath = '') {
    mode.value = 'register'
    redirect.value = redirectPath
    open.value = true
  }

  function close() {
    open.value = false
    redirect.value = ''
  }

  return { open, mode, redirect, showLogin, showRegister, close }
})
