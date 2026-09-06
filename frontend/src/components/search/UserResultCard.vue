<script setup lang="ts">
// 用户结果卡片：头像 + 昵称 + 简介，点击进入用户主页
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
    <a-avatar :size="44" :src="user.userAvatar">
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
    <span class="nx-source-tag">用户</span>
  </div>
</template>

<style scoped>
.nx-user-card {
  display: flex;
  align-items: center;
  gap: 12px;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  border-left: 3px solid var(--nx-src-user);
  padding: 12px 16px;
  cursor: pointer;
  transition: box-shadow 150ms ease;
}
.nx-user-card:hover {
  box-shadow: var(--nx-shadow-hover);
}
.nx-user-info {
  flex: 1;
  min-width: 0;
}
.nx-user-name {
  margin: 0;
  font-weight: 600;
  color: var(--nx-text-1);
}
.nx-user-profile {
  margin: 2px 0 0;
  color: var(--nx-text-3);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-source-tag {
  height: 22px;
  line-height: 22px;
  padding: 0 10px;
  border-radius: var(--nx-radius-pill);
  font-size: 12px;
  color: var(--nx-src-user);
  background: rgba(255, 138, 61, 0.1);
}
</style>
