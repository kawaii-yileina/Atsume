<script setup lang="ts">
// 首页（PLATE 图录）：以"目录"为叙事——
// 全站背景弹簧粒子网络（App.vue 挂载）+ 主题陈述 + 划线式检索框
// + 来源书脊（编号 01–04）+ 目录条目
// 结构即信息：编号对应真实存在的四个来源，不是装饰
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import SearchBox from '../components/search/SearchBox.vue'
import { getHotKeywords } from '../api/search'
import { listWorkProgress, type WatchProgress } from '../api/work'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const auth = useAuthStore()

/** 热词兜底：接口不可用时保证首页不空（真实热词由搜索历史聚合，需登录） */
const DEFAULT_HOT_WORDS = ['Spring Boot', 'Elasticsearch', 'Vue 3', '设计模式', '爬虫']
const hotWords = ref<string[]>([...DEFAULT_HOT_WORDS])

// ---- 继续观看（主页右侧） ----
const continueItems = ref<WatchProgress[]>([])

async function loadContinue() {
  if (!auth.loginUser) {
    continueItems.value = []
    return
  }
  try {
    const result = await listWorkProgress(1, 4)
    continueItems.value = result.records ?? []
  } catch {
    continueItems.value = []
  }
}

function continueText(item: WatchProgress): string {
  const unit = item.unitTitle || (item.unitIndex ? `第 ${item.unitIndex} 集/章` : '')
  const reading = item.contentType === 'novel' || item.contentType === 'comic'
  if (!unit) return '继续上次进度'
  if (reading) return `看到 ${unit}`
  const total = Math.max(0, Math.floor(item.positionSeconds || 0))
  const m = Math.floor(total / 60)
  const s = total % 60
  return `看到 ${unit} · ${m}:${String(s).padStart(2, '0')}`
}

function openContinue(item: WatchProgress) {
  router.push({
    path: '/work',
    query: {
      url: item.detailUrl || item.contentKey,
      title: item.title,
      type: item.contentType,
    },
  })
}

onMounted(async () => {
  await auth.ensureLoaded()
  void loadContinue()
  try {
    const list = await getHotKeywords(8)
    const words = list.map((item) => item.keyword).filter(Boolean)
    if (words.length) {
      hotWords.value = words
    }
  } catch {
    // 热词属于附加信息，失败时保留兜底词，不打扰用户
  }
})

watch(() => auth.loginUser, loadContinue)

/** 四个来源：编号与搜索页书脊一致 */
const SOURCES = [
  { no: '01', label: '网页', note: 'Bing · Baidu · Sogou', color: 'var(--nx-src-web)' },
  { no: '02', label: '帖子', note: '社区长文与讨论', color: 'var(--nx-src-post)' },
  { no: '03', label: '用户', note: '创作者与同好', color: 'var(--nx-src-user)' },
  { no: '04', label: '图片', note: '插画 · 图集 · 影像', color: 'var(--nx-src-picture)' },
]

function onSearch(keyword: string) {
  router.push({ path: '/search', query: { q: keyword } })
}
</script>

<template>
  <div class="nx-home">
    <!-- 主题陈述区（背景粒子场由 App.vue 全站承载） -->
    <section class="nx-home-hero">
      <div class="nx-home-hero-inner">
        <p class="nx-eyebrow nx-fade-up">聚合目录 · Index of Sources</p>
        <h1 class="nx-home-title nx-fade-up" style="animation-delay: 60ms">
          把散落各处的<br />
          图集与信息，编成一册<span class="nx-home-title-em">目录</span>。
        </h1>
        <p class="nx-home-lede nx-fade-up" style="animation-delay: 120ms">
          一次输入，连接全部信息源。网页、帖子、用户、图片——在同一页上逐条检视，不再逐站翻找。
        </p>

        <div class="nx-home-search nx-fade-up" style="animation-delay: 180ms">
          <SearchBox @search="onSearch" />
        </div>

        <div class="nx-home-hot nx-fade-up" style="animation-delay: 240ms">
          <span class="nx-eyebrow">热搜</span>
          <button
            v-for="word in hotWords"
            :key="word"
            type="button"
            class="nx-home-hotword"
            @click="onSearch(word)"
          >
            {{ word }}
          </button>
        </div>
      </div>

      <aside v-if="continueItems.length" class="nx-home-continue nx-fade-up">
        <div class="nx-home-continue-head">
          <span class="nx-eyebrow">继续观看</span>
          <router-link to="/my?tab=history" class="nx-home-continue-all">全部</router-link>
        </div>
        <button
          v-for="item in continueItems"
          :key="item.id"
          type="button"
          class="nx-home-continue-item"
          @click="openContinue(item)"
        >
          <img
            v-if="item.coverUrl"
            :src="item.coverUrl"
            alt=""
            loading="lazy"
            referrerpolicy="no-referrer"
          >
          <span v-else class="nx-home-continue-cover-fallback">{{ item.contentType }}</span>
          <span class="nx-home-continue-body">
            <span class="nx-home-continue-title">{{ item.title }}</span>
            <span class="nx-home-continue-meta">{{ continueText(item) }}</span>
          </span>
        </button>
      </aside>
    </section>

    <!-- 来源书脊：编号即来源 -->
    <section class="nx-home-spine">
      <div class="nx-home-spine-inner">
        <div
          v-for="(src, i) in SOURCES"
          :key="src.no"
          class="nx-home-source nx-fade-up"
          :style="{ '--src': src.color, animationDelay: `${300 + i * 70}ms` }"
        >
          <span class="nx-home-source-no nx-num">{{ src.no }}</span>
          <span class="nx-home-source-label">{{ src.label }}</span>
          <span class="nx-home-source-note">{{ src.note }}</span>
        </div>
      </div>
    </section>

  </div>
</template>

<style scoped>
.nx-home {
  min-height: calc(100vh - 60px);
}

/* ---- 主题陈述区 ---- */
.nx-home-hero {
  position: relative;
  overflow: hidden;
  padding: 84px 20px 56px;
  border-bottom: 1px solid var(--nx-ink);
}
.nx-home-hero-inner {
  position: relative;
  z-index: 1;
  max-width: 1000px;
  margin: 0 auto;
}
/* ---- 继续观看：窄屏在正文下方，宽屏贴到右侧留白 ---- */
.nx-home-continue {
  position: relative;
  z-index: 1;
  max-width: clamp(320px, 60vw, 640px);
  margin: clamp(22px, 2vw, 32px) auto 0;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: var(--nx-surface);
  padding: clamp(16px, 1.1vw, 26px);
  box-shadow: var(--nx-shadow-soft);
}
@media (min-width: 1800px) {
  .nx-home-continue {
    position: absolute;
    top: clamp(84px, 5vw, 120px);
    right: 28px;
    width: clamp(340px, 20vw, 480px);
    max-width: none;
    margin: 0;
  }
}
.nx-home-continue-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: clamp(8px, 0.6vw, 14px);
}
.nx-home-continue-head .nx-eyebrow {
  font-size: clamp(11px, 0.7vw, 14px);
}
.nx-home-continue-all {
  font-size: clamp(12px, 0.75vw, 15px);
  color: var(--nx-ink-3);
}
.nx-home-continue-all:hover {
  color: var(--nx-seal);
}
.nx-home-continue-item {
  display: flex;
  align-items: center;
  gap: clamp(12px, 0.8vw, 18px);
  width: 100%;
  padding: clamp(9px, 0.7vw, 16px) 0;
  border: none;
  border-top: 1px solid var(--nx-rule);
  background: none;
  text-align: left;
  cursor: pointer;
}
.nx-home-continue-item:hover .nx-home-continue-title {
  color: var(--nx-seal);
}
.nx-home-continue-item img,
.nx-home-continue-cover-fallback {
  width: clamp(54px, 3.4vw, 76px);
  height: clamp(74px, 4.6vw, 104px);
  object-fit: cover;
  border-radius: clamp(6px, 0.5vw, 10px);
  background: var(--nx-surface-hover);
  flex-shrink: 0;
}
.nx-home-continue-cover-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--nx-ink-3);
  font-size: clamp(11px, 0.65vw, 13px);
}
.nx-home-continue-body {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: clamp(4px, 0.35vw, 8px);
}
.nx-home-continue-title {
  font-size: clamp(15px, 0.95vw, 19px);
  color: var(--nx-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-home-continue-meta {
  font-size: clamp(13px, 0.8vw, 16px);
  color: var(--nx-ink-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-home-title {
  font-family: var(--nx-font-display);
  font-weight: 700;
  font-size: clamp(30px, 5vw, 54px);
  line-height: 1.2;
  letter-spacing: 0.01em;
  color: var(--nx-ink);
  margin: 18px 0 0;
}
.nx-home-title-em {
  color: var(--nx-seal);
}
.nx-home-lede {
  max-width: 660px;
  margin: 22px 0 0;
  color: var(--nx-ink-2);
  font-size: 15px;
}
.nx-home-search {
  margin-top: 38px;
  max-width: 640px;
}
.nx-home-hot {
  margin-top: 24px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 20px;
}
.nx-home-hotword {
  border: none;
  background: none;
  padding: 0;
  font-family: var(--nx-font);
  font-size: 13px;
  color: var(--nx-ink-2);
  cursor: pointer;
  border-bottom: 1px solid transparent;
  transition: color 120ms ease, border-color 120ms ease;
}
.nx-home-hotword:hover {
  color: var(--nx-seal);
  border-bottom-color: var(--nx-seal);
}

/* ---- 来源书脊（圆角卡） ---- */
.nx-home-spine {
  padding: 40px 20px 80px;
}
.nx-home-spine-inner {
  max-width: 1000px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  overflow: hidden;
  box-shadow: var(--nx-shadow-soft);
}
.nx-home-source {
  position: relative;
  padding: 26px 20px;
  border-left: 1px solid var(--nx-rule);
  display: flex;
  flex-direction: column;
  gap: 3px;
  transition: background 200ms var(--nx-ease);
}
.nx-home-source:first-child {
  border-left: none;
}
.nx-home-source:hover {
  background: var(--nx-surface-hover);
}
/* 来源色索引条：书脊上的色标 */
.nx-home-source::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
  background: var(--src);
}
.nx-home-source-no {
  font-size: 12px;
  color: var(--src);
}
.nx-home-source-label {
  font-family: var(--nx-font-display);
  font-size: 21px;
  font-weight: 600;
  color: var(--nx-ink);
}
.nx-home-source-note {
  font-size: 12px;
  color: var(--nx-ink-3);
}

@media (max-width: 768px) {
  .nx-home-hero {
    padding: 52px 20px 40px;
  }
  .nx-home-spine-inner {
    grid-template-columns: repeat(2, 1fr);
  }
  .nx-home-source:nth-child(3) {
    border-left: none;
  }
}
</style>
