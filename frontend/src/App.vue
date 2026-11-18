<script setup lang="ts">
// 应用外壳：全局 antd 主题 + 全站背景粒子场 + 顶部报头 + 路由出口
// 内容层置于粒子层之上（z-index），保证交互与可读性
import AppNavbar from './components/AppNavbar.vue'
import AuthModalHost from './components/auth/AuthModalHost.vue'
import ParticleField from './components/home/ParticleField.vue'
import { nexusTheme } from './theme/antdTheme'
</script>

<template>
  <a-config-provider :theme="nexusTheme">
    <ParticleField />
    <div class="nx-app-content">
      <AppNavbar />
      <router-view />
    </div>
    <AuthModalHost />
  </a-config-provider>
</template>

<style scoped>
.nx-app-content {
  position: relative;
  z-index: 1;
}
</style>
