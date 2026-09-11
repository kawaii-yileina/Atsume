<script setup lang="ts">
// 列表三态：加载骨架 / 空状态 / 错误重试（编码要求 §5.7，PRD §9.5）
defineProps<{
  loading: boolean
  error: boolean
  empty: boolean
  emptyText?: string
}>()

const emit = defineEmits<{
  (e: 'retry'): void
}>()
</script>

<template>
  <!-- 加载态：骨架屏，与真实卡片高度一致，避免布局跳动 -->
  <div v-if="loading" class="nx-list-state">
    <a-skeleton :rows="2" active />
  </div>

  <!-- 错误态：说明原因 + 重试动作 -->
  <div v-else-if="error" class="nx-list-state nx-list-state--center">
    <p class="nx-state-title">该来源暂时不可用</p>
    <p class="nx-state-desc">已为你展示其他来源的结果</p>
    <a-button size="small" @click="emit('retry')">重试</a-button>
  </div>

  <!-- 空态：给出下一步动作引导 -->
  <div v-else-if="empty" class="nx-list-state nx-list-state--center">
    <p class="nx-state-title">没有找到相关结果</p>
    <p class="nx-state-desc">换个关键词试试，或点击上方 Tab 查看其他来源</p>
  </div>
</template>

<style scoped>
.nx-list-state {
  padding: 20px 0;
}
.nx-list-state--center {
  text-align: center;
  padding: 56px 0;
}
.nx-state-title {
  font-family: var(--nx-font-display);
  font-size: 17px;
  font-weight: 600;
  color: var(--nx-ink);
  margin: 0 0 6px;
}
.nx-state-desc {
  color: var(--nx-ink-3);
  margin: 0 0 18px;
  font-size: 13px;
}
</style>
