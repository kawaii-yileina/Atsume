<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { UserAddOutlined, UserOutlined } from '@ant-design/icons-vue'
import type { UserVO } from '../../api/user'
import { followUser, unfollowUser, type FollowStatus } from '../../api/follow'
import {
  ensureFollowStatus,
  getCachedFollowStatus,
  setCachedFollowStatus,
} from '../../composables/useFollowStatus'
import { useAuthStore } from '../../stores/auth'
import { useAuthDialogStore } from '../../stores/authDialog'

const props = defineProps<{ user: UserVO }>()
const router = useRouter()
const auth = useAuthStore()
const authDialog = useAuthDialogStore()
const status = ref<FollowStatus>('NONE')
const statusReady = ref(false)
const followLoading = ref(false)

const viewerId = computed(() => auth.loginUser?.id ?? 0)
const isSelf = computed(() => viewerId.value === props.user.id)

function openProfile() {
  router.push(`/user/${props.user.id}`)
}

function statusText(value: FollowStatus) {
  if (value === 'FOLLOWING') return '已关注'
  if (value === 'MUTUAL') return '互相关注'
  if (value === 'FOLLOWER') return '回关'
  return '关注'
}

async function refreshStatus() {
  if (isSelf.value) {
    status.value = 'SELF'
    return
  }
  const cached = getCachedFollowStatus(viewerId.value, props.user.id)
  if (cached) {
    status.value = cached
    statusReady.value = true
    return
  }
  status.value = await ensureFollowStatus(viewerId.value, props.user.id)
  statusReady.value = true
}

async function onFollow() {
  if (!auth.loginUser) {
    message.warning('请先登录后关注')
    authDialog.showLogin()
    return
  }
  if (isSelf.value || followLoading.value) return
  followLoading.value = true
  try {
    if (status.value === 'FOLLOWING' || status.value === 'MUTUAL') {
      const wasMutual = status.value === 'MUTUAL'
      await unfollowUser(props.user.id)
      status.value = wasMutual ? 'FOLLOWER' : 'NONE'
    } else {
      const wasFollower = status.value === 'FOLLOWER'
      await followUser(props.user.id)
      status.value = wasFollower ? 'MUTUAL' : 'FOLLOWING'
    }
    setCachedFollowStatus(viewerId.value, props.user.id, status.value)
  } catch (error) {
    message.error((error as { message?: string })?.message || '操作失败')
  } finally {
    followLoading.value = false
  }
}

onMounted(refreshStatus)
watch(viewerId, refreshStatus)
</script>

<template>
  <div class="nx-user-card nx-fade-up" @click="openProfile">
    <a-avatar :size="44" shape="circle" :src="user.userAvatar">
      <template #icon><user-outlined /></template>
    </a-avatar>
    <div class="nx-user-info">
      <p class="nx-user-name">{{ user.userName || `用户${user.id}` }}</p>
      <p class="nx-user-profile">{{ user.userProfile || '这位用户还没有填写简介' }}</p>
    </div>
    <a-button
      v-if="!isSelf"
      class="nx-user-follow"
      size="small"
      :type="status === 'NONE' || status === 'FOLLOWER' ? 'primary' : 'default'"
      :loading="followLoading"
      :disabled="!statusReady"
      @click.stop="onFollow"
    >
      <template v-if="status === 'NONE' || status === 'FOLLOWER'" #icon>
        <user-add-outlined />
      </template>
      {{ statusText(status) }}
    </a-button>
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
.nx-user-follow {
  flex-shrink: 0;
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
