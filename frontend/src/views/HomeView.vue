<script setup lang="ts">
// 聚合搜索首页（PRD §10.2）：深色 Hero 舞台页
// 签名元素"数据源星座"：四个来源色节点经连接线汇入搜索框，编码"Nexus=连接"的定位
import { useRouter } from 'vue-router'
import {
  ApartmentOutlined,
  SearchOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons-vue'
import SearchBox from '../components/search/SearchBox.vue'

const router = useRouter()

const HOT_WORDS = ['Spring Boot', 'Elasticsearch', 'Vue 3', '设计模式', '爬虫']

const SOURCE_NODES = [
  { icon: '🌐', label: '网页', color: 'var(--nx-src-web)' },
  { icon: '📝', label: '帖子', color: 'var(--nx-src-post)' },
  { icon: '👤', label: '用户', color: 'var(--nx-src-user)' },
  { icon: '🖼', label: '图片', color: 'var(--nx-src-picture)' },
]

function onSearch(keyword: string) {
  router.push({ path: '/search', query: { q: keyword } })
}
</script>

<template>
  <div class="nx-home">
    <!-- Hero 舞台区 -->
    <section class="nx-hero">
      <div class="nx-hero-glow nx-hero-glow--a" aria-hidden="true" />
      <div class="nx-hero-glow nx-hero-glow--b" aria-hidden="true" />

      <h1 class="nx-hero-title">Nexus<span>Search</span></h1>
      <p class="nx-hero-slogan">一次输入，连接全部信息源</p>

      <div class="nx-hero-search">
        <SearchBox @search="onSearch" />
      </div>

      <!-- 签名元素：来源星座（四个来源色节点连向搜索框） -->
      <div class="nx-constellation" aria-hidden="true">
        <div class="nx-constellation-line" />
        <div
          v-for="node in SOURCE_NODES"
          :key="node.label"
          class="nx-constellation-node"
          :style="{ '--node-color': node.color }"
        >
          <span class="nx-constellation-icon">{{ node.icon }}</span>
          <span class="nx-constellation-label">{{ node.label }}</span>
        </div>
      </div>

      <div class="nx-hot-words">
        <span class="nx-hot-label">热搜：</span>
        <button
          v-for="word in HOT_WORDS"
          :key="word"
          type="button"
          class="nx-hot-word"
          @click="onSearch(word)"
        >
          {{ word }}
        </button>
      </div>
    </section>

    <!-- 浅色特性区 -->
    <section class="nx-features">
      <div class="nx-feature-card nx-fade-up">
        <search-outlined class="nx-feature-icon" />
        <h3>聚合搜索</h3>
        <p>网页、帖子、用户、图片四类来源并发检索，单源故障自动降级，结果始终可用。</p>
      </div>
      <div class="nx-feature-card nx-fade-up">
        <apartment-outlined class="nx-feature-icon" />
        <h3>搜索中台</h3>
        <p>新数据源只需一个适配器即可接入搜索，业务系统无需重复开发搜索能力。</p>
      </div>
      <div class="nx-feature-card nx-fade-up">
        <thunderbolt-outlined class="nx-feature-icon" />
        <h3>极速体验</h3>
        <p>Elasticsearch 全文检索与并发查询编排，搜索响应以最慢来源为上限。</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.nx-home {
  min-height: calc(100vh - 64px);
}
/* ---- Hero ---- */
.nx-hero {
  position: relative;
  background: var(--nx-bg-dark);
  padding: 88px 16px 64px;
  text-align: center;
  overflow: hidden;
}
.nx-hero-glow {
  position: absolute;
  width: 480px;
  height: 480px;
  border-radius: 50%;
  filter: blur(120px);
  pointer-events: none;
}
.nx-hero-glow--a {
  background: rgba(79, 107, 255, 0.12);
  top: -120px;
  left: -80px;
}
.nx-hero-glow--b {
  background: rgba(195, 77, 255, 0.1);
  bottom: -160px;
  right: -60px;
}
.nx-hero-title {
  position: relative;
  color: var(--nx-text-inverse);
  font-size: 28px;
  font-weight: 700;
  letter-spacing: 4px;
  margin: 0;
}
.nx-hero-title span {
  background: var(--nx-gradient);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}
.nx-hero-slogan {
  position: relative;
  color: rgba(255, 255, 255, 0.65);
  margin: 12px 0 40px;
  letter-spacing: 2px;
}
.nx-hero-search {
  position: relative;
  display: flex;
  justify-content: center;
}
/* ---- 来源星座 ---- */
.nx-constellation {
  position: relative;
  display: flex;
  justify-content: center;
  gap: 56px;
  margin: 40px auto 0;
  max-width: 560px;
}
.nx-constellation-line {
  position: absolute;
  top: 24px;
  left: 12%;
  right: 12%;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.18), transparent);
}
.nx-constellation-node {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.nx-constellation-icon {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: var(--nx-bg-dark-2);
  box-shadow: 0 0 18px 0 color-mix(in srgb, var(--node-color) 40%, transparent);
  font-size: 18px;
}
.nx-constellation-label {
  color: rgba(255, 255, 255, 0.55);
  font-size: 12px;
}
.nx-hot-words {
  position: relative;
  margin-top: 32px;
  display: flex;
  justify-content: center;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.nx-hot-label {
  color: rgba(255, 255, 255, 0.45);
  font-size: 12px;
}
.nx-hot-word {
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: transparent;
  color: rgba(255, 255, 255, 0.75);
  border-radius: var(--nx-radius-pill);
  padding: 3px 14px;
  font-size: 12px;
  cursor: pointer;
  transition: border-color 150ms ease, color 150ms ease;
}
.nx-hot-word:hover {
  border-color: var(--nx-primary);
  color: var(--nx-text-inverse);
}
/* ---- 特性区 ---- */
.nx-features {
  max-width: 1200px;
  margin: 0 auto;
  padding: 48px 16px;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 24px;
}
@media (max-width: 768px) {
  .nx-features {
    grid-template-columns: 1fr;
  }
}
.nx-feature-card {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 24px;
}
.nx-feature-icon {
  font-size: 24px;
  color: var(--nx-primary);
}
.nx-feature-card h3 {
  margin: 12px 0 8px;
  font-size: 16px;
}
.nx-feature-card p {
  margin: 0;
  color: var(--nx-text-2);
  font-size: 13px;
}
</style>
