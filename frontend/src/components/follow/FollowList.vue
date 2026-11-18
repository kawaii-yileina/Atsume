<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { UserOutlined } from '@ant-design/icons-vue'
import {
  followUser,
  listFollowers,
  listFollowing,
  unfollowUser,
  type FollowStatus,
  type FollowUser,
} from '../../api/follow'
import { useAuthStore } from '../../stores/auth'
import { useAuthDialogStore } from '../../stores/authDialog'

const props = withDefaults(defineProps<{
  userId: number
  mode: 'following' | 'followers'
  page: number
  pageSize?: number
}>(), {
  pageSize: 20,
})

const emit = defineEmits<{
  (e: 'update:page', page: number): void
  (e: 'changed'): void
}>()

const router = useRouter()
const auth = useAuthStore()
const authDialog = useAuthDialogStore()
const items = ref<FollowUser[]>([])
const total = ref(0)
const loading = ref(false)
const error = ref(false)

const isOwnList = computed(() => auth.loginUser?.id === props.userId)
const emptyText = computed(() => (
  props.mode === 'following' ? '还没有关注任何人' : '还没有粉丝'
))

async function load() {
  if (!props.userId) return
  loading.value = true
  error.value = false
  try {
    const result = props.mode === 'following'
      ? await listFollowing(props.userId, props.page, props.pageSize)
      : await listFollowers(props.userId, props.page, props.pageSize)
    items.value = result.records ?? []
    total.value = Number(result.total) || 0
  } catch {
    items.value = []
    total.value = 0
    error.value = true
  } finally {
    loading.value = false
  }
}

function openUser(item: FollowUser) {
  router.push(`/user/${item.userId}`)
}

function statusText(status: FollowStatus) {
  if (status === 'FOLLOWING') return '已关注'
  if (status === 'MUTUAL') return '互相关注'
  if (status === 'FOLLOWER') return '回关'
  return '关注'
}

async function onFollow(item: FollowUser) {
  if (!auth.loginUser) {
    message.warning('请先登录后关注')
    authDialog.showLogin()
    return
  }
  if (item.userId === auth.loginUser.id) return
  try {
    if (item.status === 'FOLLOWING' || item.status === 'MUTUAL') {
      const wasMutual = item.status === 'MUTUAL'
      await unfollowUser(item.userId)
      if (props.mode === 'following' && isOwnList.value) {
        items.value = items.value.filter((row) => row.userId !== item.userId)
        total.value = Math.max(total.value - 1, 0)
      } else {
        item.status = wasMutual ? 'FOLLOWER' : 'NONE'
      }
    } else {
      const wasFollower = item.status === 'FOLLOWER'
      await followUser(item.userId)
      item.status = wasFollower ? 'MUTUAL' : 'FOLLOWING'
    }
    emit('changed')
  } catch (err) {
    message.error((err as { message?: string })?.message || '操作失败')
  }
}

watch(
  () => [props.userId, props.mode, props.page, props.pageSize],
  load,
  { immediate: true },
)
</script>

<template>
  <div class="nx-follow-list">
    <div v-if="loading" class="nx-follow-state">
      <a-spin />
    </div>
    <div v-else-if="error" class="nx-follow-state">
      <p>列表加载失败</p>
      <a-button size="small" @click="load">重试</a-button>
    </div>
    <div v-else-if="!items.length" class="nx-follow-state">
      <user-outlined />
      <p>{{ emptyText }}</p>
    </div>
    <template v-else>
      <div class="nx-follow-items">
        <div
          v-for="item in items"
          :key="item.userId"
          class="nx-follow-item"
          @click="openUser(item)"
        >
          <a-avatar :size="46" :src="item.userAvatar">
            <template #icon><user-outlined /></template>
          </a-avatar>
          <div class="nx-follow-copy">
            <strong>{{ item.userName || `用户${item.userId}` }}</strong>
            <p>{{ item.userProfile || '暂无简介' }}</p>
          </div>
          <a-button
            v-if="item.userId !== auth.loginUser?.id"
            size="small"
            :type="item.status === 'NONE' || item.status === 'FOLLOWER' ? 'primary' : 'default'"
            @click.stop="onFollow(item)"
          >
            {{ statusText(item.status) }}
          </a-button>
        </div>
      </div>
      <div v-if="total > pageSize" class="nx-follow-pagination">
        <a-pagination
          :current="page"
          :page-size="pageSize"
          :total="total"
          size="small"
          @change="(next: number) => emit('update:page', next)"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.nx-follow-list {
  min-height: 180px;
}
.nx-follow-state {
  display: flex;
  min-height: 180px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--nx-ink-3);
  font-size: 13px;
}
.nx-follow-state :deep(svg) {
  color: var(--nx-rule-strong);
  font-size: 30px;
}
.nx-follow-state p {
  margin: 0;
}
.nx-follow-items {
  border-top: 1px solid var(--nx-rule);
}
.nx-follow-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 4px;
  border-bottom: 1px solid var(--nx-rule);
  cursor: pointer;
  transition: background 150ms ease;
}
.nx-follow-item:hover {
  background: var(--nx-surface-hover);
}
.nx-follow-copy {
  min-width: 0;
  flex: 1;
}
.nx-follow-copy strong {
  display: block;
  overflow: hidden;
  color: var(--nx-ink);
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-follow-copy p {
  margin: 3px 0 0;
  overflow: hidden;
  color: var(--nx-ink-3);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-follow-pagination {
  display: flex;
  justify-content: center;
  padding-top: 20px;
}
</style>
