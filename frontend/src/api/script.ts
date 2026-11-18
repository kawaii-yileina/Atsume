import request from './request'
import type { PageResult } from './agent'

/** 脚本开发任务 */
export interface ScriptDevTaskVO {
  id: number
  taskNo: string
  kind: string
  targetUrl?: string
  visibility: string
  status: string
  stage?: string
  roundNo?: number
  errorMessage?: string
  createTime?: string
  updateTime?: string
}

/** 脚本修订 */
export interface ScriptRevisionVO {
  id: number
  taskId: number
  taskNo?: string
  targetUrl?: string
  scriptName: string
  displayName?: string
  kind: string
  roundNo: number
  status: string
  content?: string
  metaJson?: string
  staticStatus?: string
  staticReport?: string
  aiReviewStatus?: string
  aiReviewReport?: string
  testStatus?: string
  testReport?: string
  qualityStatus?: string
  qualityReport?: string
  createTime?: string
}

export interface ScriptRevisionEventVO {
  id: number
  roundNo?: number
  eventType: string
  actor?: string
  status?: string
  summary?: string
  model?: string
  durationMs?: number
  createTime?: string
}

export interface ScriptRevisionDetailVO {
  revision: ScriptRevisionVO
  events: ScriptRevisionEventVO[]
}

export interface ScriptSourceVO {
  id: number
  scriptName: string
  searchType: string
  displayName?: string
  description?: string
  sourceUrl?: string
  ownerUserId?: number
  visibility: string
  status: string
  requiresAuth?: boolean
  imageProxy?: boolean
  imageProxyHosts?: string[]
  failureCount?: number
  lastReloadTime?: string
  createTime?: string
}

export interface LlmConfigVO {
  role: string
  roleText?: string
  baseUrl: string
  model: string
  temperature: number
  maxTokens: number
  timeoutSeconds: number
  enabled: boolean
  apiKeyMasked: string
  source: string
}

// ---------------- 用户侧 ----------------

export function createScriptTask(data: {
  kind?: string
  sourceScriptName?: string
  targetUrl: string
  requirement?: string
  visibility?: string
}) {
  return request.post<never, ScriptDevTaskVO>('/script/dev/tasks', data)
}

export function getScriptTask(taskNo: string) {
  return request.get<never, ScriptDevTaskVO>(`/script/dev/tasks/${taskNo}`)
}

export function listScriptTasks(params: { current: number; pageSize: number }) {
  return request.get<never, PageResult & { records: ScriptDevTaskVO[] }>('/script/dev/tasks', { params })
}

/** 取消排队中/执行中的开发任务（仅本人） */
export function cancelScriptTask(id: number) {
  return request.post<never, boolean>(`/script/dev/tasks/${id}/cancel`)
}

/** 重新开始失败/已取消的开发任务（仅本人） */
export function retryScriptTask(id: number) {
  return request.post<never, boolean>(`/script/dev/tasks/${id}/retry`)
}

export function listScriptRevisions(params: { current: number; pageSize: number }) {
  return request.get<never, PageResult & { records: ScriptRevisionVO[] }>('/script/revisions', { params })
}

export function getScriptRevision(id: number) {
  return request.get<never, ScriptRevisionVO>(`/script/revisions/${id}`)
}

export function applyRevision(id: number) {
  return request.post<never, boolean>(`/script/revisions/${id}/apply`)
}

export function requestPublicRevision(id: number) {
  return request.post<never, boolean>(`/script/revisions/${id}/request-public`)
}

export function deleteRevision(id: number) {
  return request.delete<never, boolean>(`/script/revisions/${id}`)
}

export function listMyScriptSources() {
  return request.get<never, ScriptSourceVO[]>('/script/sources')
}

export interface ScriptSourceContentVO {
  id: number
  scriptName: string
  displayName?: string
  content: string
}

export function getSourceContent(id: number) {
  return request.get<never, ScriptSourceContentVO>(`/script/sources/${id}/content`)
}

export function updateSourceContent(id: number, content: string) {
  return request.put<never, boolean>(`/script/sources/${id}/content`, { content })
}

export function updateSourceVisibility(id: number, visibility: string) {
  return request.put<never, boolean>(`/script/sources/${id}/visibility`, { visibility })
}

/** 启用/停用脚本源：停用后搜索不再加载，但保留内容可随时恢复 */
export function updateSourceStatus(id: number, status: 'ACTIVE' | 'DISABLED') {
  return request.put<never, boolean>(`/script/sources/${id}/status`, { status })
}

/** 删除脚本源：仅源所有者或管理员可用，删除后需重新开发才能恢复 */
export function deleteScriptSource(id: number) {
  return request.delete<never, boolean>(`/script/sources/${id}`)
}

export function updateSourceImageProxy(id: number, payload: { imageProxy?: boolean; imageProxyHosts?: string[] }) {
  return request.put<never, boolean>(`/script/sources/${id}/image-proxy`, payload)
}

// ---------------- 凭据 ----------------

export function listCredentialHosts() {
  return request.get<never, string[]>('/script/credentials')
}

export function saveCredential(data: { host: string; scriptName?: string; credential: string }) {
  return request.put<never, boolean>('/script/credentials', data)
}

export function deleteCredential(host: string) {
  return request.delete<never, boolean>('/script/credentials', { params: { host } })
}

// ---------------- 管理侧 ----------------

export function adminListRevisions(params: { current: number; pageSize: number; status?: string }) {
  return request.get<never, PageResult & { records: ScriptRevisionVO[] }>('/admin/script/revisions', { params })
}

export function adminRevisionDetail(id: number) {
  return request.get<never, ScriptRevisionDetailVO>(`/admin/script/revisions/${id}`)
}

export function adminAiReview(id: number) {
  return request.post<never, { safe: boolean; reasons: string[]; model?: string }>(
    `/admin/script/revisions/${id}/ai-review`,
  )
}

export function adminApprove(id: number) {
  return request.post<never, boolean>(`/admin/script/revisions/${id}/approve`)
}

export function adminReject(id: number, reason?: string) {
  return request.post<never, boolean>(`/admin/script/revisions/${id}/reject`, null, { params: { reason } })
}

export function adminListSources(params: {
  current: number
  pageSize: number
  visibility?: string
  status?: string
}) {
  return request.get<never, PageResult & { records: ScriptSourceVO[] }>('/admin/script/sources', { params })
}

export function adminDisableSource(id: number) {
  return request.post<never, boolean>(`/admin/script/sources/${id}/disable`)
}

export function adminEnableSource(id: number) {
  return request.post<never, boolean>(`/admin/script/sources/${id}/enable`)
}

// ---------------- LLM 配置（admin） ----------------

export function listLlmConfigs() {
  return request.get<never, LlmConfigVO[]>('/admin/llm/configs')
}

export function saveLlmConfig(
  role: string,
  data: {
    baseUrl: string
    model: string
    apiKey?: string
    temperature: number
    maxTokens: number
    timeoutSeconds: number
    enabled: boolean
  },
) {
  return request.put<never, boolean>(`/admin/llm/configs/${role}`, data)
}

export function resetLlmConfig(role: string) {
  return request.delete<never, boolean>(`/admin/llm/configs/${role}`)
}

export function reloadLlm() {
  return request.post<never, boolean>('/admin/llm/reload')
}
