<script setup lang="ts">
// 收藏按钮：跨源统一收藏入口（创新特性①）
// - 状态唯一来源 = favoriteStore（页面/网格加载时批量回填），本组件自身不发查询请求
// - 点击为开关语义（/favorite/toggle）：未收藏→收藏，已收藏→取消
// - 未登录点击引导去登录页
import { computed, ref } from 'vue'
import { message } from 'ant-design-vue'
import { StarFilled, StarOutlined } from '@ant-design/icons-vue'
import { toggleFavorite, type FavoriteAddData } from '../../api/agent'
import { useAuthStore } from '../../stores/auth'
import { useAuthDialogStore } from '../../stores/authDialog'
import { useFavoriteStore } from '../../stores/favorite'

const props = defineProps<{
  contentType: string
  source: string
  contentKey: string
  title: string
  coverUrl?: string
  detailUrl?: string
  tags?: string[]
}>()

const auth = useAuthStore()
const authDialog = useAuthDialogStore()
const favoriteStore = useFavoriteStore()
const loading = ref(false)

/** 真实收藏状态（store 未知时按未收藏渲染，回填由页面/网格负责） */
const favorited = computed(() => favoriteStore.is(props.contentType, props.contentKey))

async function onFavorite() {
  if (!auth.loginUser) {
    message.warning('请先登录后再收藏')
    authDialog.showLogin()
    return
  }
  if (loading.value) return
  loading.value = true
  try {
    const data: FavoriteAddData = {
      contentType: props.contentType,
      source: props.source,
      contentKey: props.contentKey,
      title: props.title,
      coverUrl: props.coverUrl,
      detailUrl: props.detailUrl,
      tags: props.tags,
    }
    const favoritedNow = await toggleFavorite(data)
    favoriteStore.mark(props.contentType, props.contentKey, favoritedNow)
    message.success(favoritedNow ? '已收藏' : '已取消收藏')
  } catch {
    message.error('操作失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <button
    type="button"
    class="nx-fav-btn"
    :class="{ 'nx-fav-btn--active': favorited }"
    :title="favorited ? '取消收藏' : '收藏'"
    @click.stop.prevent="onFavorite"
    @mousedown.stop
  >
    <star-filled v-if="favorited" />
    <star-outlined v-else />
  </button>
</template>

<style scoped>
.nx-fav-btn {
  border: none;
  background: transparent;
  color: var(--nx-text-3);
  cursor: pointer;
  padding: 2px 6px;
  font-size: 14px;
  line-height: 1;
  transition: color 120ms ease;
}
.nx-fav-btn:hover {
  color: var(--nx-warning);
}
.nx-fav-btn--active {
  color: var(--nx-warning);
}
</style>
