<script setup lang="ts">
// 全站背景粒子场：固定铺满视口，置于内容之下（z-index:-1）
// 纯装饰，pointer-events:none；离屏/切后台暂停与动效偏好降级由 composable 处理
import { ref } from 'vue'
import { useParticleField } from '../../composables/useParticleField'

const canvas = ref<HTMLCanvasElement | null>(null)

useParticleField(canvas)
</script>

<template>
  <canvas ref="canvas" class="nx-particle-field" aria-hidden="true" />
</template>

<style scoped>
.nx-particle-field {
  position: fixed;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: 0;
  display: block;
  pointer-events: none;
}
</style>
