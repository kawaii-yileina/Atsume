<script setup lang="ts">
// AI 智能体页（/agent）：会话列表侧栏 + 对话流（独立入口，与 /search 解耦）
import { onMounted, ref } from 'vue'
import { message } from 'ant-design-vue'
import { PlusOutlined, DeleteOutlined } from '@ant-design/icons-vue'
import AgentChat from '../components/agent/AgentChat.vue'
import {
  deleteAgentSession,
  listAgentMessages,
  listAgentSessions,
  type AgentSessionVO,
  type ChatMessageItem,
  type ResultBlock,
} from '../api/agent'
import { useAuthStore } from '../stores/auth'
import { useFavoriteStore } from '../stores/favorite'

const auth = useAuthStore()
const favoriteStore = useFavoriteStore()

/** 会话 id：登录用户复用历史，匿名用户本地生成 */
const sessionKey = ref<string>(crypto.randomUUID())
const sessions = ref<AgentSessionVO[]>([])
const messages = ref<(ChatMessageItem & { blocks?: ResultBlock[] })[]>([])

onMounted(async () => {
  await auth.ensureLoaded()
  if (auth.loginUser) {
    await loadSessions()
  }
})

async function loadSessions() {
  try {
    sessions.value = await listAgentSessions()
  } catch {
    sessions.value = []
  }
}

/** 发送消息：会话在服务端请求开始时即创建，稍候刷新侧栏让新会话立刻可见 */
function onSend(_text: string) {
  if (!auth.loginUser) return
  // 延迟刷新等待服务端 ensureSession + 标题生成完成；避免"回复完成前点新会话"丢失入口
  window.setTimeout(() => loadSessions(), 1500)
}

/** 流式结束再刷新一次（标题/时间最终态） */
function onStreamEnd() {
  if (auth.loginUser) {
    loadSessions()
  }
}

/** 切换到历史会话（结果块从持久化 JSON 还原，刷新后卡片仍在） */
async function openSession(session: AgentSessionVO) {
  try {
    const history = await listAgentMessages(session.sessionKey)
    sessionKey.value = session.sessionKey
    messages.value = history.map((msg) => ({
      ...msg,
      blocks: parseBlocks(msg.blocks),
    }))
    // 历史结果块一次性回填收藏状态（替代对消息数组的 deep watch）
    await favoriteStore.ensureKnownForBlocks(messages.value.flatMap((msg) => msg.blocks ?? []))
  } catch {
    message.error('会话加载失败')
  }
}

/** 子组件追加消息（用户消息 / AI 占位） */
function appendMessage(msg: ChatMessageItem & { blocks?: ResultBlock[] }) {
  messages.value.push(msg)
}

/** 子组件流式回写 AI 消息内容与结果块 */
function patchMessage(payload: { index: number; content?: string; blocks?: ResultBlock[] }) {
  const target = messages.value[payload.index]
  if (!target) return
  if (payload.content !== undefined) target.content = payload.content
  if (payload.blocks !== undefined) {
    target.blocks = payload.blocks
    // 结果块产生时一次性回填收藏状态
    favoriteStore.ensureKnownForBlocks(payload.blocks)
  }
}

/** 历史消息的 blocks 字段是 JSON 字符串，安全解析 */
function parseBlocks(raw: ResultBlock[] | string | null | undefined): ResultBlock[] {
  if (!raw) return []
  if (Array.isArray(raw)) return raw
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

/** 新建会话 */
function newSession() {
  sessionKey.value = crypto.randomUUID()
  messages.value = []
}

/** 删除会话 */
async function onDeleteSession(session: AgentSessionVO) {
  await deleteAgentSession(session.sessionKey)
  message.success('会话已删除')
  if (sessionKey.value === session.sessionKey) {
    newSession()
  }
  await loadSessions()
}
</script>

<template>
  <div class="nx-agent-page">
    <!-- 会话侧栏（仅登录用户） -->
    <aside v-if="auth.loginUser" class="nx-agent-sidebar nx-fade-up">
      <a-button type="primary" block @click="newSession">
        <plus-outlined /> 新会话
      </a-button>
      <div class="nx-session-list">
        <div
          v-for="session in sessions"
          :key="session.sessionKey"
          class="nx-session-item"
          :class="{ 'nx-session-item--active': session.sessionKey === sessionKey }"
          @click="openSession(session)"
        >
          <span class="nx-session-title">{{ session.title || '未命名会话' }}</span>
          <delete-outlined
            class="nx-session-delete"
            @click.stop="onDeleteSession(session)"
          />
        </div>
      </div>
    </aside>

    <!-- 对话主区 -->
    <main class="nx-agent-main nx-fade-up">
      <AgentChat
        :messages="messages"
        :session-id="sessionKey"
        @send="onSend"
        @stream-end="onStreamEnd"
        @append-message="appendMessage"
        @patch-message="patchMessage"
      />
    </main>
  </div>
</template>

<style scoped>
.nx-agent-page {
  max-width: 1200px;
  margin: 0 auto;
  padding: 12px 16px;
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 16px;
}
@media (max-width: 768px) {
  .nx-agent-page {
    grid-template-columns: 1fr;
  }
  .nx-agent-sidebar {
    display: none;
  }
}
.nx-agent-sidebar {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 12px;
  align-self: start;
}
.nx-session-list {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: 60vh;
  overflow-y: auto;
}
.nx-session-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  color: var(--nx-text-2);
  transition: background 120ms ease;
}
.nx-session-item:hover {
  background: rgba(79, 107, 255, 0.06);
}
.nx-session-item--active {
  background: rgba(79, 107, 255, 0.1);
  color: var(--nx-primary);
}
.nx-session-title {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}
.nx-session-delete {
  color: var(--nx-text-3);
  flex-shrink: 0;
}
.nx-session-delete:hover {
  color: var(--nx-error);
}
.nx-agent-main {
  background: var(--nx-bg-page);
}
</style>
