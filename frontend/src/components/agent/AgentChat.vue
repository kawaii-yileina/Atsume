<script setup lang="ts">
// 对话流组件：流式渲染（SSE）+ 结果块复用现有卡片 + 输入框
import { nextTick, ref, watch } from 'vue'
import { SendOutlined } from '@ant-design/icons-vue'
import WebResultCard from '../search/WebResultCard.vue'
import PostResultCard from '../search/PostResultCard.vue'
import UserResultCard from '../search/UserResultCard.vue'
import PictureGrid from '../search/PictureGrid.vue'
import GalleryGrid from '../gallery/GalleryGrid.vue'
import { streamAgentChat } from '../../api/agent'
import type { ChatMessageItem, ResultBlock } from '../../api/agent'
import type { PostVO } from '../../api/post'
import type { UserVO } from '../../api/user'
import type { Picture, WebResult } from '../../api/search'
import type { GalleryCardItem } from '../../api/gallery'
import { useFavoriteStore } from '../../stores/favorite'

const props = defineProps<{
  messages: (ChatMessageItem & { blocks?: ResultBlock[] })[]
  sessionId: string
}>()

const emit = defineEmits<{
  (e: 'send', message: string): void
  (e: 'stream-start'): void
  (e: 'stream-end'): void
}>()

const input = ref('')
const streaming = ref(false)
const toolStatus = ref('')
/** 本次流是否已正常收尾（done/error），用于识别连接被超时/代理掐断 */
const streamDone = ref(false)
const chatListRef = ref<HTMLElement | null>(null)
const favoriteStore = useFavoriteStore()

// AI 结果块里的 web/post/user 卡片无网格包装：统一批量回填收藏状态（一次 IO）
watch(
  () => props.messages,
  () => {
    const entries: { type: string; key: string }[] = []
    for (const msg of props.messages) {
      for (const block of msg.blocks ?? []) {
        if (block.type === 'web' || block.type === 'post' || block.type === 'user') {
          for (const item of block.items as Record<string, unknown>[]) {
            const key = favoriteStore.keyOf(block.type, item)
            if (key) entries.push({ type: block.type, key })
          }
        }
      }
    }
    favoriteStore.ensureKnown(entries)
  },
  { deep: true },
)

function send() {
  const value = input.value.trim()
  if (!value || streaming.value) return
  input.value = ''
  // 用户消息立即入列（仅此处推入一次；流式收尾由服务端历史兜底）
  props.messages.push({ role: 'user', content: value, createTime: '' })
  emit('send', value)
  startStream(value)
}

/** 流式发送：增量更新最后一条 AI 消息 */
async function startStream(message: string) {
  streaming.value = true
  toolStatus.value = ''
  streamDone.value = false
  emit('stream-start')
  // 占位的 AI 消息，流式填充
  props.messages.push({ role: 'ai', content: '', createTime: '' })
  const aiMessage = props.messages[props.messages.length - 1]

  await streamAgentChat(props.sessionId, message, {
    onDelta: (text) => {
      if (!text) return
      // 空白增量折叠：模型偶发连续空/换行 delta，配合 pre-wrap 会把气泡撑出大片空白；
      // 3+ 连续换行压成 1 个空行，开头/全空的增量直接丢弃
      const merged = (aiMessage.content + text)
        .replace(/\n{3,}/g, '\n\n')
        .replace(/^\n+/, '')
      aiMessage.content = merged.trim() === '' ? '' : merged
      scrollToBottom()
    },
    onTool: (toolName) => {
      toolStatus.value = toolName
      scrollToBottom()
    },
    onDone: (response) => {
      streamDone.value = true
      // 以服务端清理后的累积全文为准（与流式内容一致，仅去除多余空行），并挂载结果块
      if (response.reply) {
        aiMessage.content = response.reply
      }
      aiMessage.blocks = response.mode === 'ai' ? response.resultBlocks : []
      finish()
    },
    onError: (msg) => {
      streamDone.value = true
      aiMessage.content = aiMessage.content || msg
      finish()
    },
  })

  // 流结束但未收到 done/error：连接被超时或代理掐断，明确告知而不是永远转圈
  if (!streamDone.value) {
    aiMessage.content +=
      (aiMessage.content ? '\n\n' : '') + '（连接中断：本次回答未完整生成，请重试或换个更简单的问法）'
    finish()
  }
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

/** 结果块渲染分发 */
function isPostBlock(block: ResultBlock) {
  return block.type === 'post'
}
function isUserBlock(block: ResultBlock) {
  return block.type === 'user'
}
function isWebBlock(block: ResultBlock) {
  return block.type === 'web'
}
function isPictureBlock(block: ResultBlock) {
  return block.type === 'picture'
}
/** A2.3 脚本源块：插画（单图网格）/ 图集（专栏卡片）统一走 GalleryGrid */
function isGalleryBlock(block: ResultBlock) {
  return block.type === 'illustration' || block.type === 'album'
}
</script>

<template>
  <div class="nx-chat">
    <div ref="chatListRef" class="nx-chat-list">
      <!-- 欢迎语 -->
      <div v-if="messages.length === 0" class="nx-chat-welcome">
        <p class="nx-welcome-title">你好，我是 Nexus 智能体</p>
        <p class="nx-welcome-desc">用自然语言告诉我你想找什么，比如"帮我找 Spring Boot 事务相关的帖子"</p>
      </div>

      <div
        v-for="(msg, index) in messages"
        :key="index"
        class="nx-chat-msg"
        :class="`nx-chat-msg--${msg.role}`"
      >
        <div class="nx-chat-bubble">
          <p class="nx-chat-text">{{ msg.content }}</p>
        </div>
        <!-- AI 消息附带的结构化结果块 -->
        <div v-if="msg.blocks?.length" class="nx-chat-blocks">
          <template v-for="(block, bi) in msg.blocks" :key="bi">
            <div v-if="isPostBlock(block)" class="nx-block">
              <post-result-card v-for="item in block.items as PostVO[]" :key="item.id" :post="item" />
            </div>
            <div v-else-if="isUserBlock(block)" class="nx-block">
              <user-result-card v-for="item in block.items as UserVO[]" :key="item.id" :user="item" />
            </div>
            <div v-else-if="isWebBlock(block)" class="nx-block">
              <web-result-card v-for="(item, i) in block.items as WebResult[]" :key="i" :result="item" />
            </div>
            <div v-else-if="isPictureBlock(block)" class="nx-block">
              <picture-grid :pictures="block.items as Picture[]" />
            </div>
            <div v-else-if="isGalleryBlock(block)" class="nx-block">
              <gallery-grid :items="block.items as GalleryCardItem[]" />
            </div>
          </template>
        </div>
      </div>

      <!-- 加载中：工具状态或思考中 -->
      <div v-if="streaming" class="nx-chat-msg nx-chat-msg--ai">
        <div class="nx-chat-bubble nx-chat-bubble--loading">
          <a-spin size="small" />
          <span class="nx-loading-text">{{ toolStatus ? `正在调用工具：${toolStatus}` : '智能体正在思考…' }}</span>
        </div>
      </div>
    </div>

    <div class="nx-chat-input">
      <a-input
        v-model:value="input"
        placeholder="用自然语言描述你想找的内容，回车发送"
        :disabled="streaming"
        @press-enter="send"
      />
      <a-button type="primary" :loading="streaming" @click="send">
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
  padding: 80px 16px;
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
.nx-chat-msg {
  display: flex;
  flex-direction: column;
  margin-bottom: 16px;
}
.nx-chat-msg--user {
  align-items: flex-end;
}
.nx-chat-msg--ai {
  align-items: flex-start;
}
.nx-chat-bubble {
  max-width: 78%;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 10px 16px;
  box-shadow: var(--nx-shadow-hover);
}
.nx-chat-msg--user .nx-chat-bubble {
  background: var(--nx-gradient);
  color: var(--nx-text-inverse);
}
.nx-chat-bubble--loading {
  color: var(--nx-text-3);
  display: flex;
  align-items: center;
  gap: 8px;
}
.nx-loading-text {
  font-size: 13px;
}
.nx-chat-text {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}
.nx-chat-blocks {
  width: 100%;
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.nx-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.nx-chat-input {
  display: flex;
  gap: 8px;
  padding: 12px 0 0;
  border-top: 1px solid rgba(28, 32, 68, 0.06);
}
</style>
