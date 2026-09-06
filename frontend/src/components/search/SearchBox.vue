<script setup lang="ts">
// 聚合搜索框：胶囊型 + 渐变按钮 + 聚焦光晕（PRD §9.5），回车提交
import { ref } from 'vue'
import { SearchOutlined } from '@ant-design/icons-vue'

const props = defineProps<{
  /** 初始关键词（回显用） */
  initial?: string
  size?: 'large' | 'middle'
}>()

const emit = defineEmits<{
  /** 提交关键词（已 trim，空串不触发） */
  (e: 'search', keyword: string): void
}>()

const keyword = ref(props.initial ?? '')

function submit() {
  const value = keyword.value.trim()
  if (!value) return
  emit('search', value)
}
</script>

<template>
  <div class="nx-search-box" :class="`nx-search-box--${props.size ?? 'large'}`">
    <input
      v-model="keyword"
      class="nx-search-input"
      type="text"
      placeholder="搜索帖子 / 用户 / 图片 / 网页"
      aria-label="聚合搜索"
      @press-enter="submit"
      @keyup.enter="submit"
    />
    <button class="nx-search-btn" type="button" @click="submit">
      <search-outlined />
      搜索
    </button>
  </div>
</template>

<style scoped>
.nx-search-box {
  display: flex;
  align-items: center;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-pill);
  padding: 4px 4px 4px 24px;
  transition: box-shadow 180ms ease;
}
.nx-search-box:focus-within {
  box-shadow: var(--nx-focus-glow);
}
.nx-search-box--large {
  height: 56px;
  max-width: 640px;
}
.nx-search-box--middle {
  height: 44px;
  max-width: 480px;
}
.nx-search-input {
  flex: 1;
  border: none;
  outline: none;
  font-size: 15px;
  color: var(--nx-text-1);
  background: transparent;
}
.nx-search-btn {
  height: calc(100% - 4px);
  border: none;
  border-radius: var(--nx-radius-pill);
  background: var(--nx-gradient);
  color: var(--nx-text-inverse);
  padding: 0 24px;
  font-size: 14px;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: filter 120ms ease;
}
.nx-search-btn:hover {
  filter: brightness(1.06);
}
</style>
