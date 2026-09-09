<script setup lang="ts">
// 发掘页（A3.3）：口味画像驱动的候选内容流，喜欢/不喜欢反馈回写画像
// - Feed 为跨会话发掘池（pending 状态），反馈后移出列表
// - 点击卡片：图集专栏进浏览页，其余开原帖
// - AI 对话里说"发掘"也会写入同一池，两端互通
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { RobotOutlined } from '@ant-design/icons-vue'
import ListState from '../components/search/ListState.vue'
import DiscoveryCard from '../components/discovery/DiscoveryCard.vue'
import { feedbackDiscovery, getDiscoveryFeed, type DiscoveryItem } from '../api/discovery'

const router = useRouter()

const items = ref<DiscoveryItem[]>([])
const loading = ref(false)
const error = ref(false)

const empty = computed(() => !loading.value && !error.value && items.value.length === 0)

async function load() {
  loading.value = true
  error.value = false
  try {
    items.value = await getDiscoveryFeed(30)
  } catch {
    error.value = true
  } finally {
    loading.value = false
  }
}

/** 反馈：回写画像 + 移出当前列表 */
async function onFeedback(id: number, action: 'like' | 'dislike') {
  try {
    await feedbackDiscovery(id, action)
    items.value = items.value.filter((item) => item.id !== id)
    message.success(action === 'like' ? '已记录你的喜好' : '已减少此类推荐')
  } catch {
    message.error('反馈失败，请稍后重试')
  }
}

function onOpen(item: DiscoveryItem) {
  router.push({ path: '/gallery', query: { url: item.detailUrl } })
}

onMounted(load)
</script>

<template>
  <div class="nx-discover-page">
    <div class="nx-discover-head">
      <h1 class="nx-discover-title">为你发掘</h1>
      <span class="nx-lib-tag">基于你的口味画像（AI 对话里说「发掘」也会加入这里）</span>
      <router-link to="/agent" class="nx-discover-agent">
        <robot-outlined /> 去对话发掘
      </router-link>
    </div>

    <ListState
      :loading="loading"
      :error="error"
      :empty="empty"
      empty-text="发掘池还是空的：去 AI 对话说「帮我发掘点新鲜内容」，或先搜索/收藏让画像沉淀"
      @retry="load"
    />

    <div v-if="items.length" class="nx-discover-grid">
      <discovery-card
        v-for="item in items"
        :key="item.id"
        :item="item"
        @feedback="onFeedback"
        @open="onOpen"
      />
    </div>
  </div>
</template>

<style scoped>
.nx-discover-page {
  max-width: 1000px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-discover-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.nx-discover-title {
  font-size: 18px;
  font-weight: 600;
  margin: 0;
}
.nx-discover-agent {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--nx-primary);
  font-size: 13px;
}
.nx-discover-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(168px, 1fr));
  gap: 12px;
}
</style>
