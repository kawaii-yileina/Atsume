<script setup lang="ts">
// 用户结果卡片（PLATE）：方形头像 + 昵称 + 简介，来源色标
import { useRouter } from 'vue-router'
import { UserOutlined } from '@ant-design/icons-vue'
import type { UserVO } from '../../api/user'
import FavoriteButton from '../favorite/FavoriteButton.vue'

const props = defineProps<{ user: UserVO }>()
const router = useRouter()

function openProfile() {
  router.push(`/user/${props.user.id}`)
}
</script>

<template>
  <div class="nx-user-card nx-fade-up" @click="openProfile">
    <a-avatar :size="44" shape="square" :src="user.userAvatar">
      <template #icon><user-outlined /></template>
    </a-avatar>
    <div class="nx-user-info">
      <p class="nx-user-name">{{ user.userName || `用户${user.id}` }}</p>
      <p class="nx-user-profile">{{ user.userProfile || '这个用户很神秘，什么都没有留下' }}</p>
    </div>
    <favorite-button
      content-type="user"
      source="nexus"
      :content-key="String(user.id)"
      :title="user.userName || `用户${user.id}`"
      :detail-url="`/user/${user.id}`"
    />
    <span class="nx-source-tag nx-num">用户</span>
  </div>
</template>

<style scoped>
.nx-user-card {
  display: flex;
  align-items: center;
  gap: 14px;
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-left: 3px solid var(--nx-src-user);
  border-radius: var(--nx-radius-card);
  padding: 14px 16px;
  cursor: pointer;
  transition: border-color 150ms ease, background 150ms ease, transform 200ms var(--nx-ease),
    box-shadow 200ms var(--nx-ease);
}
.nx-user-card:hover {
  border-color: var(--nx-rule-strong);
  border-left-color: var(--nx-src-user);
  background: var(--nx-surface-hover);
  transform: translateY(-2px);
  box-shadow: var(--nx-shadow-hover);
}
.nx-user-info {
  flex: 1;
  min-width: 0;
}
.nx-user-name {
  margin: 0;
  font-family: var(--nx-font-display);
  font-weight: 600;
  font-size: 15px;
  color: var(--nx-ink);
}
.nx-user-profile {
  margin: 3px 0 0;
  color: var(--nx-ink-3);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-source-tag {
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--nx-src-user);
  border: 1px solid currentColor;
  border-radius: var(--nx-radius-pill);
  padding: 1px 8px;
  line-height: 16px;
}
</style>
