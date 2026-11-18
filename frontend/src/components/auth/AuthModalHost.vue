<script setup lang="ts">
import LoginModal from './LoginModal.vue'
import RegisterModal from './RegisterModal.vue'
import { useAuthDialogStore } from '../../stores/authDialog'

const dialog = useAuthDialogStore()

function close() {
  dialog.close()
}

function toRegister() {
  dialog.showRegister(dialog.redirect)
}

function toLogin() {
  dialog.showLogin(dialog.redirect)
}
</script>

<template>
  <LoginModal
    :open="dialog.open && dialog.mode === 'login'"
    :redirect="dialog.redirect"
    @update:open="(open: boolean) => { if (!open) close() }"
    @register="toRegister"
    @success="close"
  />
  <RegisterModal
    :open="dialog.open && dialog.mode === 'register'"
    @update:open="(open: boolean) => { if (!open) close() }"
    @login="toLogin"
    @success="toLogin"
  />
</template>
