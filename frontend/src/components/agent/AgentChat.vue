<script setup lang="ts">
// 对话流（A4.3）：SSE 流式 + 停止生成 + 失败重试 + 推荐提问 + 结构化结果卡片
import { nextTick, ref, watch } from 'vue'
import { SendOutlined, StopOutlined } from '@ant-design/icons-vue'
import ChatMessage from './ChatMessage.vue'
import { streamAgentChat } from '../../api/agent'
import type { ChatMessageItem, ResultBlock } from '../../api/agent'

type ChatItem = ChatMessageItem & { blocks?: ResultBlock[] }

const props = defineProps<{
  messages: ChatItem[]
  sessionId: string
}>()

const emit = defineEmits<{
  (e: 'send', message: string): void
  (e: 'stream-start'): void
  (e: 'stream-end'): void
  (e: 'append-message', message: ChatItem): void
  (e: 'patch-message', payload: { index: number; content?: string; blocks?: ResultBlock[] }): void
}>()

/** 空会话时的推荐提问：覆盖搜索、图集、插画、订阅四类常用意图 */
const SUGGESTIONS = [
  '找一些 Spring Boot 事务相关的帖子',
  '帮我找 cosplay 图集',
  '推荐一些插画',
  '看看最近热门的网页结果',
]

const input = ref('')
const streaming = ref(false)
const toolStatus = ref('')
/** 本次流是否已正常收尾（done/error），用于识别连接被超时/代理掐断 */
const streamDone = ref(false)
const aborted = ref(false)
const retryable = ref(false)
const lastPrompt = ref('')
const lastAiIndex = ref(-1)
const chatListRef = ref<HTMLElement | null>(null)
let controller: AbortController | null = null
let abortedByUser = false

function send() {
  const value = input.value.trim()
  if (!value || streaming.value) return
  input.value = ''
  sendText(value)
}

/** 推荐提问 / 输入框共用的发送入口 */
function sendText(value: string) {
  const text = value.trim()
  if (!text || streaming.value) return
  const aiIndex = props.messages.length + 1
  emit('append-message', { role: 'user', content: text, createTime: '' })
  emit('append-message', { role: 'ai', content: '', createTime: '' })
  emit('send', text)
  void startStream(text, aiIndex)
}

/**
 * 开始一次流式回答
 * @param message 用户问题
 * @param index 本次 AI 消息在父组件数组中的下标（重试时复用同一条气泡）
 */
async function startStream(message: string, index: number) {
  // 记录本次流所属会话：会话切换后所有回调都丢弃，避免内容写进新会话的消息数组
  const streamSessionId = props.sessionId
  const patch = (payload: { index: number; content?: string; blocks?: ResultBlock[] }) => {
    if (props.sessionId === streamSessionId) {
      emit('patch-message', payload)
    }
  }
  const sessionChanged = () => props.sessionId !== streamSessionId

  streaming.value = true
  toolStatus.value = ''
  streamDone.value = false
  aborted.value = false
  retryable.value = false
  abortedByUser = false
  lastPrompt.value = message
  lastAiIndex.value = index
  emit('stream-start')
  patch({ index, content: '', blocks: [] })

  let streamContent = ''
  controller = new AbortController()

  try {
    await streamAgentChat(streamSessionId, message, {
      onDelta: (text) => {
        if (!text) return
        // 空白增量折叠：模型偶发连续空行 delta，避免气泡被撑出大片空白
        const merged = (streamContent + text)
          .replace(/\n{3,}/g, '\n\n')
          .replace(/^\n+/, '')
        streamContent = merged.trim() === '' ? '' : merged
        patch({ index, content: streamContent })
        scrollToBottom()
      },
      onTool: (toolName) => {
        toolStatus.value = toolName
        scrollToBottom()
      },
      onDone: (response) => {
        streamDone.value = true
        // 以服务端清理后的累积全文为准，并挂载结果块
        const content = response.reply || streamContent
        const blocks = response.mode === 'ai' ? response.resultBlocks : []
        patch({ index, content, blocks })
      },
      onError: (msg) => {
        streamDone.value = true
        retryable.value = true
        patch({ index, content: streamContent || msg })
      },
    }, controller.signal)
  } catch {
    if (abortedByUser) {
      aborted.value = true
    } else {
      // 网络层中断（fetch 抛错）：保留已生成内容并允许重试
      patch({
        index,
        content: streamContent ? `${streamContent}\n\n（连接中断，请重试）` : '（连接中断，请重试）',
      })
      retryable.value = true
    }
  } finally {
    controller = null
  }

  if (!sessionChanged()) {
    if (aborted.value) {
      const stopped = streamContent ? `${streamContent}\n\n（已停止生成）` : '（已停止生成）'
      patch({ index, content: stopped })
      retryable.value = true
    } else if (!streamDone.value && !retryable.value) {
      // 流结束但未收到 done/error：连接被超时或代理掐断，明确告知而不是一直转圈
      const notice = '（连接中断：本次回答未完整生成，请重试或换个更简单的问法）'
      patch({ index, content: streamContent ? `${streamContent}\n\n${notice}` : notice })
      retryable.value = true
    }
  }
  finish()
}

/** 停止生成：中断 fetch，保留已输出内容 */
function stop() {
  if (!streaming.value) return
  abortedByUser = true
  controller?.abort()
}

/** 重试上一条问题：复用原 AI 气泡，不重复插入用户消息 */
function retry() {
  if (streaming.value || !lastPrompt.value) return
  void startStream(lastPrompt.value, lastAiIndex.value)
}

function finish() {
  streaming.value = false
  toolStatus.value = ''
  emit('stream-end')
  scrollToBottom()
}

function scrollToBottom() {
  nextTick(() => chatListRef.value?.scrollTo({ top: chatListRef.value.scrollHeight, behavior: 'smooth' }))
}

// 切换会话/历史加载时滚到底部
watch(
  () => props.messages.length,
  () => scrollToBottom(),
)

// 切换会话时中断上一会话的流，并清掉重试入口，避免内容串到新会话
watch(
  () => props.sessionId,
  () => {
    if (streaming.value) {
      abortedByUser = true
      controller?.abort()
    }
    retryable.value = false
    lastPrompt.value = ''
    lastAiIndex.value = -1
  },
)
</script>

<template>
  <div class="nx-chat">
    <div ref="chatListRef" class="nx-chat-list">
      <!-- 欢迎语 + 推荐提问 -->
      <div v-if="messages.length === 0" class="nx-chat-welcome">
        <p class="nx-welcome-title">你好，我是 Nexus 智能体</p>
        <p class="nx-welcome-desc">用自然语言告诉我你想找什么，我会自己挑选数据源并整理结果。</p>
        <div class="nx-suggestions">
          <button
            v-for="item in SUGGESTIONS"
            :key="item"
            type="button"
            class="nx-suggestion"
            @click="sendText(item)"
          >
            {{ item }}
          </button>
        </div>
      </div>

      <ChatMessage
        v-for="(msg, index) in messages"
        :key="index"
        :message="msg"
        :streaming="streaming && index === lastAiIndex"
        :tool-status="toolStatus"
      />

      <div v-if="retryable && !streaming" class="nx-chat-retry">
        <a-button size="small" @click="retry">重试上一条</a-button>
      </div>
    </div>

    <div class="nx-chat-input">
      <a-input
        v-model:value="input"
        placeholder="用自然语言描述你想找的内容，回车发送"
        :disabled="streaming"
        @press-enter="send"
      />
      <a-button v-if="streaming" danger @click="stop">
        <stop-outlined />
      </a-button>
      <a-button v-else type="primary" @click="send">
        <send-outlined />
      </a-button>
    </div>
  </div>
</template>

<style scoped>
.nx-chat {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 64px - 24px);
}
.nx-chat-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px 4px;
}
.nx-chat-welcome {
  text-align: center;
  padding: 64px 16px 40px;
}
.nx-welcome-title {
  font-size: 18px;
  font-weight: 600;
  margin: 0 0 8px;
}
.nx-welcome-desc {
  color: var(--nx-text-3);
  margin: 0;
}
.nx-suggestions {
  margin: 20px auto 0;
  max-width: 520px;
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
}
.nx-suggestion {
  border: 1px solid var(--nx-rule);
  background: var(--nx-surface);
  border-radius: 999px;
  padding: 6px 14px;
  font-family: var(--nx-font);
  font-size: 13px;
  color: var(--nx-ink-2);
  cursor: pointer;
  transition: color 120ms ease, border-color 120ms ease;
}
.nx-suggestion:hover {
  color: var(--nx-seal);
  border-color: var(--nx-seal);
}
.nx-chat-retry {
  display: flex;
  justify-content: center;
  padding: 4px 0 12px;
}
.nx-chat-input {
  display: flex;
  gap: 8px;
  padding: 12px 0 0;
  border-top: 1px solid var(--nx-rule);
}
</style>
