<script setup lang="ts">
// 单条对话消息（A4.3）：AI 回答 Markdown 渲染 + 复制 + 结构化结果卡片
import { computed, ref } from 'vue'
import { CheckOutlined, CopyOutlined } from '@ant-design/icons-vue'
import WebResultCard from '../search/WebResultCard.vue'
import PostResultCard from '../search/PostResultCard.vue'
import UserResultCard from '../search/UserResultCard.vue'
import PictureGrid from '../search/PictureGrid.vue'
import GalleryGrid from '../gallery/GalleryGrid.vue'
import { renderMarkdown } from './markdown'
import type { ChatMessageItem, ResultBlock } from '../../api/agent'
import type { PostVO } from '../../api/post'
import type { UserVO } from '../../api/user'
import type { Picture, WebResult } from '../../api/search'
import type { GalleryCardItem } from '../../api/gallery'

const props = defineProps<{
  message: ChatMessageItem & { blocks?: ResultBlock[] }
  streaming?: boolean
  toolStatus?: string
}>()

const isAi = computed(() => props.message.role === 'ai')

/** 流式过程中实时渲染，用户能看到排版逐步成形 */
const html = computed(() => (isAi.value && props.message.content ? renderMarkdown(props.message.content) : ''))

const copied = ref(false)

async function copy() {
  const text = props.message.content
  if (!text) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      fallbackCopy(text)
    }
    copied.value = true
    window.setTimeout(() => {
      copied.value = false
    }, 1500)
  } catch {
    // 复制失败属于非关键操作，不打断对话
  }
}

function fallbackCopy(text: string) {
  const textarea = document.createElement('textarea')
  textarea.value = text
  textarea.style.position = 'fixed'
  textarea.style.opacity = '0'
  document.body.appendChild(textarea)
  textarea.select()
  document.execCommand('copy')
  document.body.removeChild(textarea)
}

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
/** 插画（单图网格）与图集（专栏卡片）统一走 GalleryGrid */
function isGalleryBlock(block: ResultBlock) {
  return block.type === 'illustration' || block.type === 'album'
}
</script>

<template>
  <div class="nx-chat-msg" :class="`nx-chat-msg--${props.message.role}`">
    <div class="nx-chat-bubble" :class="{ 'nx-chat-bubble--loading': isAi && streaming && !message.content }">
      <template v-if="isAi">
        <div v-if="streaming && !message.content" class="nx-loading">
          <a-spin size="small" />
          <span>{{ props.toolStatus ? `正在调用工具：${props.toolStatus}` : '智能体正在思考…' }}</span>
        </div>
        <div v-else-if="html" class="nx-markdown" v-html="html" />
        <!-- 渲染异常时回退为纯文本，避免回答直接消失 -->
        <p v-else class="nx-chat-text">{{ message.content }}</p>
        <button v-if="message.content && !streaming" type="button" class="nx-copy" title="复制回答" @click="copy">
          <check-outlined v-if="copied" />
          <copy-outlined v-else />
        </button>
      </template>
      <p v-else class="nx-chat-text">{{ message.content }}</p>
    </div>

    <div v-if="message.blocks?.length" class="nx-chat-blocks">
      <template v-for="(block, bi) in message.blocks" :key="bi">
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
</template>

<style scoped>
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
  position: relative;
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
}
.nx-loading {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.nx-chat-text {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}
.nx-copy {
  position: absolute;
  top: 6px;
  right: 8px;
  border: none;
  background: none;
  padding: 2px;
  color: var(--nx-text-3);
  cursor: pointer;
  opacity: 0;
  transition: opacity 120ms ease, color 120ms ease;
}
.nx-chat-bubble:hover .nx-copy {
  opacity: 1;
}
/* 触屏设备没有 hover，复制按钮常显 */
@media (hover: none) {
  .nx-copy {
    opacity: 1;
  }
}
.nx-copy:hover {
  color: var(--nx-seal);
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

/* ---- Markdown 排版 ---- */
.nx-markdown {
  font-size: 14px;
  line-height: 1.65;
  word-break: break-word;
}
.nx-markdown :deep(p) {
  margin: 0 0 8px;
}
.nx-markdown :deep(p:last-child) {
  margin-bottom: 0;
}
.nx-markdown :deep(h1),
.nx-markdown :deep(h2),
.nx-markdown :deep(h3),
.nx-markdown :deep(h4) {
  font-family: var(--nx-font-display);
  margin: 12px 0 6px;
  line-height: 1.35;
}
.nx-markdown :deep(ul),
.nx-markdown :deep(ol) {
  margin: 6px 0;
  padding-left: 20px;
}
.nx-markdown :deep(code) {
  font-family: var(--nx-font-mono);
  font-size: 12px;
  background: var(--nx-bg-page);
  border-radius: 4px;
  padding: 1px 5px;
}
.nx-markdown :deep(pre) {
  background: var(--nx-bg-page);
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-sm);
  padding: 10px 12px;
  overflow-x: auto;
  margin: 8px 0;
}
.nx-markdown :deep(pre code) {
  background: none;
  padding: 0;
}
.nx-markdown :deep(blockquote) {
  margin: 8px 0;
  padding-left: 10px;
  border-left: 2px solid var(--nx-seal);
  color: var(--nx-ink-2);
}
.nx-markdown :deep(a) {
  color: var(--nx-seal);
  text-decoration: underline;
}
.nx-markdown :deep(table) {
  border-collapse: collapse;
  margin: 8px 0;
  font-size: 13px;
}
.nx-markdown :deep(th),
.nx-markdown :deep(td) {
  border: 1px solid var(--nx-rule);
  padding: 4px 8px;
}
</style>
