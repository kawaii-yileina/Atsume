<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { MailOutlined, MessageOutlined } from '@ant-design/icons-vue'
import { useAuthStore } from '../stores/auth'
import {
  listConversations,
  listMessages,
  markConversationRead,
  sendMessage,
  type Conversation,
  type PrivateMessage,
} from '../api/message'
import { listFollowing, type FollowUser } from '../api/follow'
import { getUserById, type UserVO } from '../api/user'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const conversations = ref<Conversation[]>([])
const selectedPeerId = ref<number | null>(null)
const directPeer = ref<UserVO | null>(null)
const messages = ref<PrivateMessage[]>([])
const loading = ref(false)
const sending = ref(false)
const draft = ref('')
const composeVisible = ref(false)
const composeLoading = ref(false)
const composeFollowing = ref<FollowUser[]>([])
const chatBody = ref<HTMLDivElement | null>(null)
let timer: number | undefined

const selectedConversation = computed(() =>
  conversations.value.find((item) => item.peerId === selectedPeerId.value) ?? null,
)
const peerName = computed(() =>
  selectedConversation.value?.peerName
  || directPeer.value?.userName
  || (selectedPeerId.value ? `用户${selectedPeerId.value}` : ''),
)
const peerAvatar = computed(() =>
  selectedConversation.value?.peerAvatar
  || directPeer.value?.userAvatar,
)

function parseTime(value?: string) {
  if (!value) return 0
  return new Date(value.replace(' ', 'T')).getTime() || 0
}

function pad(value: number) {
  return String(value).padStart(2, '0')
}

function formatConversationTime(value?: string) {
  const time = parseTime(value)
  if (!time) return ''
  const date = new Date(time)
  const now = new Date()
  if (date.toDateString() === now.toDateString()) {
    return `${pad(date.getHours())}:${pad(date.getMinutes())}`
  }
  if (date.getFullYear() === now.getFullYear()) {
    return `${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
  }
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function formatMessageTime(value?: string) {
  const time = parseTime(value)
  if (!time) return ''
  const date = new Date(time)
  const now = new Date()
  const clock = `${pad(date.getHours())}:${pad(date.getMinutes())}`
  if (date.toDateString() === now.toDateString()) return clock
  if (date.getFullYear() === now.getFullYear()) {
    return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${clock}`
  }
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${clock}`
}

const renderedMessages = computed(() =>
  messages.value.map((item, index) => {
    const current = parseTime(item.createTime)
    const previous = index > 0 ? parseTime(messages.value[index - 1].createTime) : 0
    return {
      ...item,
      showTime: !previous || current - previous > 5 * 60 * 1000,
      timeLabel: formatMessageTime(item.createTime),
    }
  }),
)

function scrollToBottom() {
  nextTick(() => {
    if (chatBody.value) {
      chatBody.value.scrollTop = chatBody.value.scrollHeight
    }
  })
}

async function loadConversationList() {
  try {
    conversations.value = await listConversations()
    if (selectedPeerId.value == null) {
      const queryPeer = Number(route.query.user)
      const initial = Number.isFinite(queryPeer) && queryPeer > 0
        ? queryPeer
        : conversations.value[0]?.peerId
      if (initial) {
        selectedPeerId.value = initial
        await ensurePeerInfo(initial)
        await loadMessages(initial)
      }
    }
  } catch {
    conversations.value = []
  }
}

async function openCompose() {
  if (!auth.loginUser) {
    message.warning('请先登录')
    return
  }
  composeVisible.value = true
  composeLoading.value = true
  try {
    const result = await listFollowing(auth.loginUser.id, 1, 20)
    composeFollowing.value = result.records ?? []
  } catch {
    composeFollowing.value = []
  } finally {
    composeLoading.value = false
  }
}

async function startCompose(item: FollowUser) {
  composeVisible.value = false
  await selectConversation(item.userId)
}

async function ensurePeerInfo(peerId: number) {
  if (conversations.value.some((item) => item.peerId === peerId)) {
    directPeer.value = null
    return
  }
  try {
    directPeer.value = await getUserById(peerId)
  } catch {
    directPeer.value = null
  }
}

async function loadMessages(peerId: number, silent = false) {
  if (!silent) loading.value = true
  try {
    const next = await listMessages(peerId)
    messages.value = next
    if (next.length) {
      const ids = next.map((item) => item.id)
      await markConversationRead(peerId, Math.min(...ids), Math.max(...ids))
      const current = conversations.value.find((item) => item.peerId === peerId)
      if (current) current.unreadCount = 0
      window.dispatchEvent(new Event('nexus-message-refresh'))
    }
    scrollToBottom()
  } catch {
    if (!silent) messages.value = []
  } finally {
    if (!silent) loading.value = false
  }
}

async function selectConversation(peerId: number) {
  if (selectedPeerId.value === peerId) return
  selectedPeerId.value = peerId
  directPeer.value = null
  messages.value = []
  await router.replace({ path: '/messages', query: { user: peerId } })
  await ensurePeerInfo(peerId)
  await loadMessages(peerId)
}

async function onSend() {
  const content = draft.value.trim()
  if (!content || !selectedPeerId.value || sending.value) return
  if (content.length > 500) {
    message.warning('消息最多 500 字')
    return
  }
  sending.value = true
  try {
    const sent = await sendMessage({ toUserId: selectedPeerId.value, content })
    messages.value.push(sent)
    draft.value = ''
    scrollToBottom()
    await loadConversationList()
    window.dispatchEvent(new Event('nexus-message-refresh'))
  } finally {
    sending.value = false
  }
}

onMounted(async () => {
  await auth.ensureLoaded()
  await loadConversationList()
  timer = window.setInterval(async () => {
    await loadConversationList()
    if (selectedPeerId.value) {
      await loadMessages(selectedPeerId.value, true)
    }
  }, 5000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="nx-message-page">
    <div class="nx-message-container">
      <header class="nx-message-heading">
        <div class="nx-message-heading-main">
          <h1>消息中心</h1>
          <span class="nx-message-heading-count">
            {{ conversations.length ? `${conversations.length} 个会话` : '私信' }}
          </span>
        </div>
        <nav class="nx-message-tabs" aria-label="消息分类">
          <button type="button" class="is-active">私信</button>
          <button type="button" class="nx-message-start-btn" @click="openCompose">
            <message-outlined />
            发起私信
          </button>
        </nav>
      </header>

      <div class="nx-message-shell">
        <aside class="nx-message-side">
          <div class="nx-message-side-head">最近会话</div>
          <div v-if="conversations.length" class="nx-message-conversations">
            <button
              v-for="item in conversations"
              :key="item.peerId"
              type="button"
              class="nx-message-conversation"
              :class="{ 'is-active': item.peerId === selectedPeerId }"
              @click="selectConversation(item.peerId)"
            >
              <a-avatar :size="42" :src="item.peerAvatar">
                {{ (item.peerName || '?').slice(0, 1) }}
              </a-avatar>
              <div class="nx-message-conversation-copy">
                <div class="nx-message-conversation-top">
                  <span>{{ item.peerName }}</span>
                  <time>{{ formatConversationTime(item.lastTime) }}</time>
                </div>
                <p>{{ item.lastContent }}</p>
              </div>
              <a-badge v-if="item.unreadCount > 0" :count="item.unreadCount" size="small" />
            </button>
          </div>
          <div v-else class="nx-message-side-empty">
            <mail-outlined />
            <p>暂无会话</p>
          </div>
        </aside>

        <section v-if="selectedPeerId" class="nx-message-chat">
          <header class="nx-message-chat-head">
            <a-avatar :size="34" :src="peerAvatar">
              {{ (peerName || '?').slice(0, 1) }}
            </a-avatar>
            <div class="nx-message-chat-peer">
              <strong>{{ peerName }}</strong>
              <span>私信</span>
            </div>
          </header>

          <div ref="chatBody" class="nx-message-chat-body">
            <a-spin v-if="loading" />
            <template v-for="item in renderedMessages" :key="item.id">
              <div v-if="item.showTime" class="nx-message-time">{{ item.timeLabel }}</div>
              <div class="nx-message-row" :class="{ 'is-mine': item.fromMe }">
                <a-avatar v-if="!item.fromMe" :size="36" :src="peerAvatar">
                  {{ (peerName || '?').slice(0, 1) }}
                </a-avatar>
                <div class="nx-message-bubble">{{ item.content }}</div>
                <a-avatar v-if="item.fromMe" :size="36" :src="auth.loginUser?.userAvatar">
                  {{ (auth.loginUser?.userName || '我').slice(0, 1) }}
                </a-avatar>
              </div>
            </template>
            <div v-if="!loading && !messages.length" class="nx-message-start">
              <message-outlined />
              <p>还没有消息，和对方打个招呼吧</p>
            </div>
          </div>

          <footer class="nx-message-compose">
            <a-textarea
              v-model:value="draft"
              class="nx-message-input"
              :maxlength="500"
              :auto-size="{ minRows: 3, maxRows: 5 }"
              placeholder="输入消息"
              @press-enter.exact.prevent="onSend"
            />
            <div class="nx-message-compose-bar">
              <span>{{ draft.length }}/500</span>
              <a-button
                class="nx-message-send"
                type="primary"
                :loading="sending"
                :disabled="!draft.trim()"
                @click="onSend"
              >
                发送
              </a-button>
            </div>
          </footer>
        </section>

        <section v-else class="nx-message-chat nx-message-chat--empty">
          <message-outlined />
          <p>选择一个会话开始私信</p>
        </section>
      </div>

      <a-modal v-model:open="composeVisible" title="发起私信" :footer="null" width="420px">
        <a-spin :spinning="composeLoading">
          <div v-if="composeFollowing.length" class="nx-message-picker">
            <button
              v-for="item in composeFollowing"
              :key="item.userId"
              type="button"
              class="nx-message-picker-item"
              @click="startCompose(item)"
            >
              <a-avatar :size="38" :src="item.userAvatar">
                {{ (item.userName || '?').slice(0, 1) }}
              </a-avatar>
              <span>{{ item.userName }}</span>
            </button>
          </div>
          <div v-else-if="!composeLoading" class="nx-message-picker-empty">
            还没有关注任何人
          </div>
        </a-spin>
      </a-modal>
    </div>
  </div>
</template>

<style scoped>
.nx-message-page {
  min-height: calc(100vh - 60px);
  padding: 20px 24px 24px;
  background: #f1f2f3;
}
.nx-message-container {
  width: min(1120px, 100%);
  margin: 0 auto;
}
.nx-message-heading {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 12px;
}
.nx-message-heading-main {
  display: flex;
  align-items: baseline;
  gap: 12px;
}
.nx-message-heading h1 {
  margin: 0;
  color: #18191c;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.4;
}
.nx-message-heading-count {
  color: #9499a0;
  font-size: 12px;
}
.nx-message-tabs {
  display: flex;
  align-items: center;
  height: 32px;
}
.nx-message-tabs button {
  align-self: stretch;
  padding: 0 4px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: #61666d;
  cursor: pointer;
  font-size: 14px;
}
.nx-message-tabs button.is-active {
  border-bottom-color: #00aeec;
  color: #00aeec;
  font-weight: 500;
}
.nx-message-tabs .nx-message-start-btn {
  display: inline-flex;
  height: 28px;
  align-self: center;
  align-items: center;
  gap: 5px;
  margin-left: 14px;
  padding: 0 11px;
  border: 1px solid #00aeec;
  border-radius: 6px;
  color: #00aeec;
  font-size: 12px;
}
.nx-message-tabs .nx-message-start-btn:hover {
  background: #e9f8fe;
}
.nx-message-shell {
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  height: min(700px, calc(100vh - 152px));
  min-height: 520px;
  overflow: hidden;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
}
.nx-message-side {
  display: flex;
  min-height: 0;
  flex-direction: column;
  border-right: 1px solid #e3e5e7;
  background: #fff;
}
.nx-message-side-head {
  display: flex;
  height: 54px;
  flex-shrink: 0;
  align-items: center;
  padding: 0 16px;
  border-bottom: 1px solid #f1f2f3;
  color: #18191c;
  font-size: 14px;
  font-weight: 600;
}
.nx-message-picker {
  display: flex;
  max-height: 360px;
  flex-direction: column;
  overflow-y: auto;
}
.nx-message-picker-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 9px 4px;
  border: 0;
  border-bottom: 1px solid #f1f2f3;
  background: transparent;
  color: #18191c;
  cursor: pointer;
  font-size: 14px;
  text-align: left;
}
.nx-message-picker-item:hover {
  background: #f6f7f8;
}
.nx-message-picker-empty {
  padding: 48px 0;
  color: #9499a0;
  font-size: 13px;
  text-align: center;
}
.nx-message-conversations {
  min-height: 0;
  flex: 1;
  overflow-y: auto;
}
.nx-message-conversation {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 11px 14px;
  border: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.15s ease;
}
.nx-message-conversation:hover {
  background: #f6f7f8;
}
.nx-message-conversation.is-active {
  background: #f1f2f3;
}
.nx-message-conversation.is-active .nx-message-conversation-top span {
  color: #00aeec;
}
.nx-message-conversation-copy {
  min-width: 0;
  flex: 1;
}
.nx-message-conversation-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.nx-message-conversation-top span {
  overflow: hidden;
  color: #18191c;
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-message-conversation-top time {
  flex-shrink: 0;
  color: #9499a0;
  font-size: 12px;
}
.nx-message-conversation-copy p {
  margin: 3px 0 0;
  overflow: hidden;
  color: #9499a0;
  font-size: 12px;
  line-height: 18px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-message-side-empty {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #9499a0;
  font-size: 12px;
}
.nx-message-side-empty :deep(svg) {
  color: #c9ccd0;
  font-size: 30px;
}
.nx-message-side-empty p,
.nx-message-start p,
.nx-message-chat--empty p {
  margin: 0;
}
.nx-message-chat {
  display: flex;
  height: 100%;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  flex-direction: column;
  background: #f7f8fa;
}
.nx-message-chat--empty {
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #9499a0;
  font-size: 12px;
}
.nx-message-chat--empty :deep(svg) {
  color: #c9ccd0;
  font-size: 34px;
}
.nx-message-chat-head {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 58px;
  flex-shrink: 0;
  padding: 0 20px;
  border-bottom: 1px solid #e3e5e7;
  background: #fff;
}
.nx-message-chat-peer {
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.nx-message-chat-peer strong {
  color: #18191c;
  font-size: 14px;
  font-weight: 600;
}
.nx-message-chat-peer span {
  color: #9499a0;
  font-size: 11px;
}
.nx-message-chat-body {
  min-height: 0;
  flex: 1;
  overflow-y: auto;
  padding: 14px 24px 8px;
}
.nx-message-time {
  margin: 10px 0 14px;
  color: #9499a0;
  text-align: center;
  font-size: 12px;
}
.nx-message-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 14px;
}
.nx-message-row.is-mine {
  justify-content: flex-end;
}
.nx-message-bubble {
  max-width: min(64%, 520px);
  padding: 9px 13px;
  border-radius: 6px;
  background: #fff;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.08);
  color: #18191c;
  font-size: 14px;
  line-height: 1.55;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.nx-message-row.is-mine .nx-message-bubble {
  background: #00aeec;
  box-shadow: none;
  color: #fff;
}
.nx-message-start {
  display: flex;
  height: 100%;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #9499a0;
  font-size: 12px;
}
.nx-message-start :deep(svg) {
  color: #c9ccd0;
  font-size: 34px;
}
.nx-message-compose {
  flex-shrink: 0;
  padding: 10px 16px 12px;
  border-top: 1px solid #e3e5e7;
  background: #fff;
}
.nx-message-input {
  padding: 4px 2px !important;
  border: 0 !important;
  background: transparent !important;
  box-shadow: none !important;
  color: #18191c;
  font-size: 14px;
  line-height: 1.55;
  resize: none;
}
.nx-message-input:focus {
  border: 0 !important;
  box-shadow: none !important;
}
.nx-message-input::placeholder {
  color: #c9ccd0;
}
.nx-message-compose-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 14px;
  margin-top: 6px;
  color: #9499a0;
  font-size: 12px;
}
.nx-message-send {
  height: 32px;
  padding: 0 20px;
  border-color: #00aeec;
  border-radius: 6px;
  background: #00aeec;
  box-shadow: none;
  font-size: 13px;
}
.nx-message-send:hover,
.nx-message-send:focus {
  border-color: #33beef;
  background: #33beef;
}
.nx-message-send:disabled {
  border-color: #e3e5e7;
  background: #e3e5e7;
  color: #9499a0;
}
@media (max-width: 760px) {
  .nx-message-page {
    padding: 12px;
  }
  .nx-message-heading {
    align-items: center;
  }
  .nx-message-heading h1 {
    font-size: 20px;
  }
  .nx-message-shell {
    grid-template-columns: 1fr;
    height: auto;
    min-height: 0;
  }
  .nx-message-side {
    max-height: 246px;
    border-right: 0;
    border-bottom: 1px solid #e3e5e7;
  }
  .nx-message-conversations {
    max-height: 192px;
  }
  .nx-message-chat {
    min-height: 520px;
  }
}
</style>
