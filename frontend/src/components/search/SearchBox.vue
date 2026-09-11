<script setup lang="ts">
// 聚合检索框（PLATE）：划线式输入 + 印章红方块按钮，非胶囊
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
  <div class="nx-searchbox" :class="`nx-searchbox--${props.size ?? 'large'}`">
    <search-outlined class="nx-searchbox-icon" />
    <input
      v-model="keyword"
      class="nx-searchbox-input"
      type="text"
      placeholder="检索帖子 / 用户 / 图片 / 网页"
      aria-label="聚合搜索"
      @keyup.enter="submit"
    />
    <button class="nx-searchbox-btn" type="button" @click="submit">搜索</button>
  </div>
</template>

<style scoped>
.nx-searchbox {
  display: flex;
  align-items: center;
  gap: 12px;
  border-bottom: 2px solid var(--nx-ink);
  padding-bottom: 10px;
  transition: border-color 160ms ease;
}
.nx-searchbox:focus-within {
  border-bottom-color: var(--nx-seal);
}
.nx-searchbox-icon {
  color: var(--nx-ink-3);
  font-size: 16px;
  transition: color 160ms ease;
}
.nx-searchbox:focus-within .nx-searchbox-icon {
  color: var(--nx-seal);
}
.nx-searchbox-input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  background: transparent;
  font-family: var(--nx-font);
  font-size: 18px;
  color: var(--nx-ink);
  padding: 4px 0;
}
.nx-searchbox-input::placeholder {
  color: var(--nx-ink-3);
}
.nx-searchbox-btn {
  flex-shrink: 0;
  border: none;
  background: var(--nx-seal);
  color: var(--nx-text-inverse);
  font-family: var(--nx-font);
  font-size: 14px;
  letter-spacing: 0.06em;
  padding: 9px 26px;
  border-radius: var(--nx-radius-sm);
  cursor: pointer;
  transition: background 120ms ease, transform 160ms var(--nx-ease), box-shadow 160ms var(--nx-ease);
}
.nx-searchbox-btn:hover {
  background: var(--nx-seal-deep);
  transform: translateY(-1px);
  box-shadow: 0 6px 16px rgba(192, 57, 43, 0.24);
}
.nx-searchbox-btn:active {
  transform: translateY(0);
}
.nx-searchbox--middle {
  gap: 10px;
  padding-bottom: 7px;
}
.nx-searchbox--middle .nx-searchbox-input {
  font-size: 15px;
}
.nx-searchbox--middle .nx-searchbox-btn {
  padding: 6px 18px;
  font-size: 13px;
}
</style>
