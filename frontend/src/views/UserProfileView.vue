<script setup lang="ts">
// 用户主页：展示资料和帖子，本人可修改昵称、头像和简介。
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { CheckOutlined, MessageOutlined, UserAddOutlined, UserOutlined } from '@ant-design/icons-vue'
import PostResultCard from '../components/search/PostResultCard.vue'
import ListState from '../components/search/ListState.vue'
import AvatarCropperModal from '../components/user/AvatarCropperModal.vue'
import FollowList from '../components/follow/FollowList.vue'
import { getCurrentUser, getUserById, updateUser, type UserVO } from '../api/user'
import { listPostsByUser, type PostVO } from '../api/post'
import { uploadFile } from '../api/upload'
import {
  followUser,
  getFollowStats,
  getFollowStatus,
  unfollowUser,
  type FollowStats,
  type FollowStatus,
} from '../api/follow'
import { useAuthStore } from '../stores/auth'
import { useAuthDialogStore } from '../stores/authDialog'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const authDialog = useAuthDialogStore()
const user = ref<UserVO | null>(null)
const posts = ref<PostVO[]>([])
const postsTotal = ref(0)
const followStats = ref<FollowStats>({ followingCount: 0, followerCount: 0 })
const activeTab = ref<'works' | 'following' | 'followers'>('works')
const listPage = ref(1)
const loading = ref(true)
const postsError = ref(false)
const editing = ref(false)
const saving = ref(false)
const avatarUploading = ref(false)
const avatarProgress = ref(0)
const cropVisible = ref(false)
const cropSrc = ref('')
const fileInput = ref<HTMLInputElement | null>(null)
const followStatus = ref<FollowStatus>('NONE')
const followStatusLoaded = ref(false)
const followBusy = ref(false)

const form = reactive({
  userName: '',
  userAvatar: '',
  userProfile: '',
})

const isSelf = computed(() => Boolean(auth.loginUser && user.value
  && auth.loginUser.id === user.value.id))

function syncRouteTab() {
  const tab = route.query.tab
  activeTab.value = tab === 'following' || tab === 'followers' ? tab : 'works'
  const page = Number(route.query.page)
  listPage.value = Number.isFinite(page) && page > 0 ? Math.floor(page) : 1
}

async function setTab(tab: 'works' | 'following' | 'followers') {
  activeTab.value = tab
  listPage.value = 1
  const query: Record<string, string> = {}
  if (tab !== 'works') {
    query.tab = tab
    query.page = '1'
  }
  await router.replace({ path: route.path, query })
}

async function changeListPage(page: number) {
  listPage.value = page
  await router.replace({
    path: route.path,
    query: { tab: activeTab.value, page: String(page) },
  })
}

async function refreshStats() {
  if (!user.value) return
  try {
    followStats.value = await getFollowStats(user.value.id)
  } catch {
    // 统计失败不影响页面主体
  }
}

async function refreshFollowStatus() {
  if (!auth.loginUser || !user.value || isSelf.value) {
    followStatusLoaded.value = true
    return
  }
  try {
    const result = await getFollowStatus(user.value.id)
    followStatus.value = result.status
  } catch {
    followStatus.value = 'NONE'
  } finally {
    followStatusLoaded.value = true
  }
}

async function toggleFollow() {
  if (!user.value || followBusy.value) return
  if (!auth.loginUser) {
    message.warning('请先登录后关注')
    authDialog.showLogin()
    return
  }
  followBusy.value = true
  try {
    if (followStatus.value === 'FOLLOWING' || followStatus.value === 'MUTUAL') {
      const wasMutual = followStatus.value === 'MUTUAL'
      await unfollowUser(user.value.id)
      followStatus.value = wasMutual ? 'FOLLOWER' : 'NONE'
      message.success('已取消关注')
    } else {
      const wasFollower = followStatus.value === 'FOLLOWER'
      await followUser(user.value.id)
      followStatus.value = wasFollower ? 'MUTUAL' : 'FOLLOWING'
      message.success('已关注')
    }
    await refreshStats()
  } catch (error) {
    message.error((error as { message?: string })?.message || '操作失败')
  } finally {
    followBusy.value = false
  }
}

function openMessage() {
  if (!user.value) return
  if (!auth.loginUser) {
    message.warning('请先登录后发私信')
    authDialog.showLogin()
    return
  }
  router.push({ path: '/messages', query: { user: user.value.id } })
}

watch(
  () => [route.query.tab, route.query.page],
  syncRouteTab,
)

onMounted(async () => {
  await auth.ensureLoaded()
  syncRouteTab()
  const userId = Number(route.params.id)
  if (!Number.isFinite(userId) || userId <= 0) {
    loading.value = false
    return
  }
  try {
    user.value = await getUserById(userId)
  } catch {
    user.value = null
  }
  try {
    const result = await listPostsByUser(userId)
    posts.value = result.records
    postsTotal.value = Number(result.total) || result.records.length
    postsError.value = false
  } catch {
    postsError.value = true
  }
  await Promise.all([refreshFollowStatus(), refreshStats()])
  loading.value = false
})

function openEdit() {
  if (!user.value) return
  form.userName = user.value.userName ?? ''
  form.userAvatar = user.value.userAvatar ?? ''
  form.userProfile = user.value.userProfile ?? ''
  avatarProgress.value = 0
  editing.value = true
}

async function onAvatarFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!file.type.startsWith('image/')) {
    message.warning('头像只能选择图片')
    return
  }
  const reader = new FileReader()
  reader.onload = () => {
    cropSrc.value = String(reader.result || '')
    cropVisible.value = Boolean(cropSrc.value)
  }
  reader.onerror = () => message.error('图片读取失败，请重试')
  reader.readAsDataURL(file)
}

async function onAvatarCropped(file: File) {
  avatarUploading.value = true
  avatarProgress.value = 0
  try {
    form.userAvatar = await uploadFile(file, {
      chunkSize: 1024 * 1024,
      onProgress: (percent) => {
        avatarProgress.value = percent
      },
    })
    message.success('头像上传完成')
  } catch (error) {
    message.error((error as { message?: string })?.message || '头像上传失败，请重试')
  } finally {
    avatarUploading.value = false
  }
}

async function saveProfile() {
  if (!user.value) return
  const userName = form.userName.trim()
  if (!userName) {
    message.warning('昵称不能为空')
    return
  }
  saving.value = true
  try {
    await updateUser({
      id: user.value.id,
      userName,
      userAvatar: form.userAvatar,
      userProfile: form.userProfile.trim(),
    })
    const current = await getCurrentUser()
    auth.setLoginUser(current)
    user.value = await getUserById(user.value.id)
    editing.value = false
    message.success('资料已更新')
  } catch (error) {
    message.error((error as { message?: string })?.message || '资料保存失败，请稍后重试')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="nx-profile-page">
    <section class="nx-profile-hero nx-fade-up">
      <a-avatar :size="96" shape="circle" :src="user?.userAvatar">
        <template #icon><user-outlined /></template>
      </a-avatar>
      <div class="nx-profile-info">
        <h2 class="nx-profile-name">{{ user?.userName || '用户' }}</h2>
        <div class="nx-profile-stats">
          <button type="button" :class="{ 'is-active': activeTab === 'following' }" @click="setTab('following')">
            <strong>{{ followStats.followingCount }}</strong>
            <span>关注</span>
          </button>
          <button type="button" :class="{ 'is-active': activeTab === 'followers' }" @click="setTab('followers')">
            <strong>{{ followStats.followerCount }}</strong>
            <span>粉丝</span>
          </button>
          <button type="button" :class="{ 'is-active': activeTab === 'works' }" @click="setTab('works')">
            <strong>{{ postsTotal }}</strong>
            <span>作品</span>
          </button>
        </div>
        <p class="nx-profile-bio">{{ user?.userProfile || '暂无简介' }}</p>
      </div>
      <div v-if="!isSelf" class="nx-profile-actions">
        <a-button @click="openMessage">
          <template #icon><message-outlined /></template>
          发私信
        </a-button>
        <a-button
          v-if="followStatusLoaded && (followStatus === 'NONE' || followStatus === 'FOLLOWER')"
          type="primary"
          :loading="followBusy"
          @click="toggleFollow"
        >
          <template #icon><user-add-outlined /></template>
          {{ followStatus === 'FOLLOWER' ? '回关' : '关注' }}
        </a-button>
        <a-button
          v-else-if="followStatus === 'FOLLOWING' || followStatus === 'MUTUAL'"
          :loading="followBusy"
          @click="toggleFollow"
        >
          <template #icon><check-outlined /></template>
          {{ followStatus === 'MUTUAL' ? '互相关注' : '已关注' }}
        </a-button>
      </div>
      <a-button v-if="isSelf" class="nx-profile-edit" @click="openEdit">编辑资料</a-button>
    </section>

    <nav class="nx-profile-tabs" aria-label="个人主页内容">
      <button type="button" :class="{ 'is-active': activeTab === 'works' }" @click="setTab('works')">作品</button>
      <button type="button" :class="{ 'is-active': activeTab === 'following' }" @click="setTab('following')">关注</button>
      <button type="button" :class="{ 'is-active': activeTab === 'followers' }" @click="setTab('followers')">粉丝</button>
    </nav>

    <section v-if="activeTab === 'works'" class="nx-profile-posts">
      <ListState :loading="loading" :error="postsError" :empty="posts.length === 0" />
      <div class="nx-profile-list">
        <post-result-card v-for="post in posts" :key="post.id" :post="post" />
      </div>
    </section>

    <section v-else-if="user" class="nx-profile-social">
      <FollowList
        :user-id="user.id"
        :mode="activeTab"
        :page="listPage"
        @update:page="changeListPage"
        @changed="refreshStats"
      />
    </section>

    <a-modal
      v-model:open="editing"
      title="编辑个人资料"
      ok-text="保存"
      cancel-text="取消"
      :confirm-loading="saving"
      @ok="saveProfile"
    >
      <a-form layout="vertical">
        <a-form-item label="头像">
          <div class="nx-avatar-edit">
            <a-avatar :size="72" shape="circle" :src="form.userAvatar">
              <template #icon><user-outlined /></template>
            </a-avatar>
            <div>
              <input ref="fileInput" type="file" accept="image/*" hidden @change="onAvatarFile">
              <a-button :loading="avatarUploading" @click="fileInput?.click()">上传头像</a-button>
              <span v-if="avatarUploading" class="nx-upload-progress">{{ avatarProgress }}%</span>
            </div>
          </div>
        </a-form-item>
        <a-form-item label="昵称">
          <a-input v-model:value="form.userName" :maxlength="64" show-count placeholder="输入昵称" />
        </a-form-item>
        <a-form-item label="个人简介">
          <a-textarea
            v-model:value="form.userProfile"
            :maxlength="512"
            :rows="3"
            show-count
            placeholder="介绍一下自己"
          />
        </a-form-item>
      </a-form>
    </a-modal>

    <AvatarCropperModal
      v-model:open="cropVisible"
      :src="cropSrc"
      @confirm="onAvatarCropped"
    />
  </div>
</template>

<style scoped>
.nx-profile-page {
  max-width: 800px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-profile-hero {
  display: flex;
  align-items: center;
  gap: 16px;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 24px;
  margin-bottom: 24px;
}
.nx-profile-info {
  min-width: 0;
  flex: 1;
}
.nx-profile-name {
  margin: 0;
}
.nx-profile-stats {
  display: flex;
  align-items: center;
  gap: 22px;
  margin-top: 10px;
}
.nx-profile-stats button {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 1px;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
}
.nx-profile-stats strong {
  color: var(--nx-ink);
  font-family: var(--nx-font-display);
  font-size: 20px;
  font-weight: 700;
  line-height: 1.2;
  transition: color 150ms ease;
}
.nx-profile-stats span {
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-profile-stats button:hover strong,
.nx-profile-stats button.is-active strong {
  color: var(--nx-seal);
}
.nx-profile-bio {
  margin: 8px 0 0;
  color: var(--nx-text-2);
}
.nx-profile-tabs {
  display: flex;
  gap: 26px;
  margin-bottom: 18px;
  border-bottom: 1px solid var(--nx-rule);
}
.nx-profile-tabs button {
  padding: 10px 1px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: var(--nx-text-2);
  cursor: pointer;
  font-size: 14px;
}
.nx-profile-tabs button.is-active {
  border-bottom-color: var(--nx-seal);
  color: var(--nx-ink);
  font-weight: 600;
}
.nx-profile-social {
  min-height: 220px;
}
.nx-profile-edit {
  margin-left: auto;
}
.nx-profile-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}
.nx-profile-posts h3 {
  margin: 0 0 12px;
}
.nx-profile-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.nx-avatar-edit {
  display: flex;
  align-items: center;
  gap: 16px;
}
.nx-upload-progress {
  margin-left: 8px;
  color: var(--nx-text-3);
  font-size: 12px;
}
</style>



