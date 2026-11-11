<script setup lang="ts">
// 搜索结果页 - 全部态（四源分区）：只负责展示，数据与动作由父组件注入
import WebResultCard from './WebResultCard.vue'
import PostResultCard from './PostResultCard.vue'
import UserResultCard from './UserResultCard.vue'
import PictureGrid from './PictureGrid.vue'
import ListState from './ListState.vue'
import type { SearchVO } from '../../api/search'

const props = defineProps<{
  vo: SearchVO | null
  loading: boolean
  error: boolean
}>()

const emit = defineEmits<{
  (e: 'retry'): void
  (e: 'switch-tab', type: string): void
}>()
</script>

<template>
  <ListState
    :loading="props.loading"
    :error="props.error"
    :empty="!props.loading && !props.error && !props.vo"
    empty-text="换个关键词试试"
    @retry="emit('retry')"
  />
  <template v-if="props.vo && !props.loading">
    <!-- 网页结果分区 -->
    <section v-if="props.vo.webList?.length" class="nx-section">
      <div class="nx-section-head">
        <h2 class="nx-section-title"><span class="nx-section-no nx-num">01</span> 网页结果</h2>
        <button class="nx-more" type="button" @click="emit('switch-tab', 'web')">查看更多 →</button>
      </div>
      <div class="nx-card-list">
        <web-result-card
          v-for="(item, i) in props.vo.webList.slice(0, 6)"
          :key="item.url + i"
          :result="item"
          :style="{ animationDelay: `${i * 60}ms` }"
        />
      </div>
    </section>

    <!-- 帖子分区 -->
    <section v-if="props.vo.postList?.length" class="nx-section">
      <div class="nx-section-head">
        <h2 class="nx-section-title"><span class="nx-section-no nx-num">02</span> 帖子</h2>
        <button class="nx-more" type="button" @click="emit('switch-tab', 'post')">查看更多 →</button>
      </div>
      <div class="nx-card-list">
        <post-result-card
          v-for="(item, i) in props.vo.postList.slice(0, 6)"
          :key="item.id"
          :post="item"
          :style="{ animationDelay: `${i * 60}ms` }"
        />
      </div>
    </section>

    <!-- 用户分区 -->
    <section v-if="props.vo.userList?.length" class="nx-section">
      <div class="nx-section-head">
        <h2 class="nx-section-title"><span class="nx-section-no nx-num">03</span> 用户</h2>
        <button class="nx-more" type="button" @click="emit('switch-tab', 'user')">查看更多 →</button>
      </div>
      <div class="nx-card-list">
        <user-result-card v-for="item in props.vo.userList.slice(0, 4)" :key="item.id" :user="item" />
      </div>
    </section>

    <!-- 图片分区 -->
    <section v-if="props.vo.pictureList?.length" class="nx-section">
      <div class="nx-section-head">
        <h2 class="nx-section-title"><span class="nx-section-no nx-num">04</span> 图片</h2>
        <button class="nx-more" type="button" @click="emit('switch-tab', 'picture')">查看更多 →</button>
      </div>
      <picture-grid :pictures="props.vo.pictureList" />
    </section>

    <!-- 全部为空 -->
    <a-empty
      v-if="!props.loading && !props.vo?.webList?.length && !props.vo?.postList?.length
        && !props.vo?.userList?.length && !props.vo?.pictureList?.length"
      description="没有找到相关结果，换个关键词试试"
      class="nx-all-empty"
    />
  </template>
</template>

<style scoped>
.nx-section {
  margin-top: 34px;
}
.nx-section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  border-top: 1px solid var(--nx-ink);
  padding-top: 10px;
  margin-bottom: 14px;
}
.nx-section-title {
  font-family: var(--nx-font-display);
  font-size: 17px;
  font-weight: 600;
  margin: 0;
  display: flex;
  align-items: baseline;
  gap: 10px;
  color: var(--nx-ink);
}
.nx-section-no {
  font-size: 11px;
  color: var(--nx-ink-3);
}
.nx-more {
  border: none;
  background: none;
  padding: 0;
  font-family: var(--nx-font);
  font-size: 12px;
  color: var(--nx-ink-2);
  cursor: pointer;
  transition: color 120ms ease;
}
.nx-more:hover {
  color: var(--nx-seal);
}
.nx-card-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 12px;
}
.nx-all-empty {
  margin-top: 64px;
}
</style>
