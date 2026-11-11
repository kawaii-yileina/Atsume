<script setup lang="ts">
// 首页（PLATE 图录）：以"目录"为叙事——
// 全站背景弹簧粒子网络（App.vue 挂载）+ 主题陈述 + 划线式检索框
// + 来源书脊（编号 01–04）+ 目录条目
// 结构即信息：编号对应真实存在的四个来源，不是装饰
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import SearchBox from '../components/search/SearchBox.vue'
import { getHotKeywords } from '../api/search'

const router = useRouter()

/** 热词兜底：接口不可用时保证首页不空（真实热词由搜索历史聚合，需求 R10） */
const DEFAULT_HOT_WORDS = ['Spring Boot', 'Elasticsearch', 'Vue 3', '设计模式', '爬虫']
const hotWords = ref<string[]>([...DEFAULT_HOT_WORDS])

onMounted(async () => {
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

/** 四个来源：编号与搜索页书脊一致 */
const SOURCES = [
  { no: '01', label: '网页', note: 'Bing · Baidu · Sogou', color: 'var(--nx-src-web)' },
  { no: '02', label: '帖子', note: '社区长文与讨论', color: 'var(--nx-src-post)' },
  { no: '03', label: '用户', note: '创作者与同好', color: 'var(--nx-src-user)' },
  { no: '04', label: '图片', note: '插画 · 图集 · 影像', color: 'var(--nx-src-picture)' },
]

/** 能力目录：以 § 编号呈现，如画集前的目次 */
const ENTRIES = [
  { no: '§01', title: '聚合搜索', desc: '网页、帖子、用户、图片四类来源并发检索，单源故障自动降级，结果始终可用。' },
  { no: '§02', title: '搜索中台', desc: '新数据源只需一个适配器即可接入搜索，业务系统无需重复开发搜索能力。' },
  { no: '§03', title: '极速体验', desc: 'Elasticsearch 全文检索与并发查询编排，搜索响应以最慢来源为上限。' },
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
          图集与信息，编成一部<span class="nx-home-title-em">目录</span>。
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

    <!-- 目录条目 -->
    <section class="nx-home-entries">
      <div class="nx-home-entries-inner">
        <p class="nx-eyebrow">目录 · Contents</p>
        <article
          v-for="(entry, i) in ENTRIES"
          :key="entry.no"
          class="nx-home-entry nx-fade-up"
          :style="{ animationDelay: `${480 + i * 70}ms` }"
        >
          <span class="nx-home-entry-no nx-num">{{ entry.no }}</span>
          <h3 class="nx-home-entry-title">{{ entry.title }}</h3>
          <p class="nx-home-entry-desc">{{ entry.desc }}</p>
        </article>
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
  padding: 40px 20px 0;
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

/* ---- 目录条目 ---- */
.nx-home-entries {
  padding: 48px 20px 80px;
}
.nx-home-entries-inner {
  max-width: 1000px;
  margin: 0 auto;
}
.nx-home-entry {
  display: grid;
  grid-template-columns: 84px 170px 1fr;
  gap: 18px;
  align-items: baseline;
  padding: 22px 12px;
  margin: 0 -12px;
  border-top: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-sm);
  transition: background 200ms var(--nx-ease);
}
.nx-home-entry:hover {
  background: var(--nx-surface);
}
.nx-home-entries-inner .nx-eyebrow {
  margin-bottom: 10px;
}
.nx-home-entry-no {
  font-size: 12px;
  color: var(--nx-ink-3);
}
.nx-home-entry-title {
  font-family: var(--nx-font-display);
  font-size: 19px;
  font-weight: 600;
  margin: 0;
  color: var(--nx-ink);
}
.nx-home-entry-desc {
  margin: 0;
  color: var(--nx-ink-2);
  font-size: 14px;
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
  .nx-home-entry {
    grid-template-columns: 1fr;
    gap: 4px;
  }
}
</style>
