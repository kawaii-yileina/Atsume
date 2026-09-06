<script setup lang="ts">
// 应用外壳：仅承载全局导航与路由出口（保持薄壳，功能全部下沉到子组件）
import AppNavbar from './components/AppNavbar.vue'
</script>

<template>
  <AppNavbar />
  <router-view />
</template>
