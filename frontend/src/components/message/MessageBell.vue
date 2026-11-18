<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MailOutlined } from '@ant-design/icons-vue'
import { getUnreadMessageCount, listConversations, type Conversation } from '../../api/message'

const router = useRouter()
const unread = ref(0)
const conversations = ref<Conversation[]>([])
const loading = ref(false)
let timer: number | undefined

async function refreshUnread() {
  try {
    unread.value = Number(await getUnreadMessageCount()) || 0
  } catch {
    // 导航角标失败时静默保留上一次状态
  }
}

async function loadConversations() {
  loading.value = true
  try {
    conversations.value = await listConversations()
  } catch {
    conversations.value = []
  } finally {
    loading.value = false
  }
}

async function refreshAll() {
  await Promise.allSettled([refreshUnread(), loadConversations()])
}

function openConversation(item: Conversation) {
  router.push({ path: '/messages', query: { user: item.peerId } })
}

function openMessages() {
  router.push('/messages')
}

function formatTime(value?: string) {
  if (!value) return ''
  const date = new Date(value.replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return ''
  const now = new Date()
  const clock = `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  if (date.toDateString() === now.toDateString()) return clock
  if (date.getFullYear() === now.getFullYear()) {
    return `${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
  }
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

onMounted(() => {
  refreshAll()
  timer = window.setInterval(refreshUnread, 15000)
  window.addEventListener('nexus-message-refresh', refreshAll)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
  window.removeEventListener('nexus-message-refresh', refreshAll)
})
</script>

<template>
  <a-dropdown :trigger="['hover']" placement="bottomRight" @openChange="loadConversations">
    <button type="button" class="nx-message-bell" aria-label="私信" @click="openMessages">
      <span class="nx-message-bell-glyph">
        <a-badge :count="unread" :overflow-count="99" size="small">
          <mail-outlined />
        </a-badge>
      </span>
      <span class="nx-message-bell-label">私信</span>
    </button>
    <template #overlay>
      <div class="nx-msg-popover">
        <div class="nx-msg-popover-head">
          <strong>消息</strong>
          <span v-if="unread > 0">{{ unread }} 条未读</span>
        </div>
        <div v-if="loading" class="nx-msg-popover-loading">加载中…</div>
        <div v-else-if="conversations.length" class="nx-msg-popover-list">
          <button
            v-for="item in conversations.slice(0, 6)"
            :key="item.peerId"
            type="button"
            class="nx-msg-popover-item"
            @click="openConversation(item)"
          >
            <a-avatar :size="34" :src="item.peerAvatar">
              {{ (item.peerName || '?').slice(0, 1) }}
            </a-avatar>
            <div class="nx-msg-popover-copy">
              <div class="nx-msg-popover-name">
                <span>{{ item.peerName }}</span>
                <time>{{ formatTime(item.lastTime) }}</time>
              </div>
              <p>{{ item.lastContent }}</p>
            </div>
            <a-badge v-if="item.unreadCount > 0" :count="item.unreadCount" size="small" />
          </button>
        </div>
        <div v-else class="nx-msg-popover-empty">暂无消息</div>
        <button type="button" class="nx-msg-popover-all" @click="openMessages">
          查看全部私信
        </button>
      </div>
    </template>
  </a-dropdown>
</template>

<style scoped>
.nx-message-bell {
  display: flex;
  width: 56px;
  height: 54px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  padding: 0;
  border: 0;
  background: transparent;
  color: #61666d;
  cursor: pointer;
  line-height: 1;
}
.nx-message-bell-glyph {
  display: flex;
  height: 24px;
  align-items: center;
  justify-content: center;
  font-size: 23px;
  transition: color 160ms ease;
}
.nx-message-bell-label {
  color: inherit;
  font-size: 12px;
  line-height: 1.2;
}
.nx-message-bell:hover {
  color: #00aeec;
}
.nx-message-bell:hover .nx-message-bell-glyph {
  animation: nx-mail-jump 420ms var(--nx-ease);
}
@keyframes nx-mail-jump {
  0%,
  100% {
    transform: translateY(0);
  }
  38% {
    transform: translateY(-4px);
  }
  68% {
    transform: translateY(1px);
  }
}
.nx-msg-popover {
  width: 320px;
  overflow: hidden;
  border: 1px solid #e3e5e7;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12);
}
.nx-msg-popover-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 13px 16px;
  border-bottom: 1px solid #f1f2f3;
  color: #18191c;
  font-size: 14px;
}
.nx-msg-popover-head span {
  color: #00aeec;
  font-size: 12px;
}
.nx-msg-popover-list {
  max-height: 352px;
  overflow-y: auto;
}
.nx-msg-popover-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 16px;
  border: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.nx-msg-popover-item:hover {
  background: #f6f7f8;
}
.nx-msg-popover-copy {
  min-width: 0;
  flex: 1;
}
.nx-msg-popover-name {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: #18191c;
  font-size: 13px;
}
.nx-msg-popover-name time {
  flex-shrink: 0;
  color: #9499a0;
  font-size: 11px;
}
.nx-msg-popover-copy p {
  margin: 3px 0 0;
  overflow: hidden;
  color: #9499a0;
  font-size: 12px;
  line-height: 17px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-msg-popover-empty,
.nx-msg-popover-loading {
  padding: 24px;
  color: #9499a0;
  text-align: center;
  font-size: 12px;
}
.nx-msg-popover-all {
  width: 100%;
  padding: 10px;
  border: 0;
  border-top: 1px solid #f1f2f3;
  background: transparent;
  color: #00aeec;
  cursor: pointer;
  font-size: 12px;
}
.nx-msg-popover-all:hover {
  background: #f6f7f8;
}
</style>
