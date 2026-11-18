import request from './request'

export interface UploadSession {
  uploadId: string
  fileName: string
  fileSize: number
  chunkSize: number
  totalChunks: number
  uploadedChunks: number[]
  complete: boolean
  url: string
}

const DEFAULT_CHUNK_SIZE = 5 * 1024 * 1024
const STORAGE_PREFIX = 'nexus-upload:'

export interface UploadOptions {
  chunkSize?: number
  onProgress?: (percent: number) => void
  signal?: AbortSignal
}

function initUpload(file: File, chunkSize: number) {
  return request.post<never, UploadSession>('/upload/init', {
    fileName: file.name,
    fileSize: file.size,
    contentType: file.type || 'application/octet-stream',
    chunkSize,
    totalChunks: Math.max(1, Math.ceil(file.size / chunkSize)),
  })
}

function uploadChunk(uploadId: string, index: number, chunk: Blob, fileName: string, signal?: AbortSignal) {
  const form = new FormData()
  form.append('file', chunk, fileName)
  return request.put<never, UploadSession>(`/upload/${uploadId}/chunks/${index}`, form, {
    timeout: 60000,
    signal,
  })
}

function uploadStatus(uploadId: string) {
  return request.get<never, UploadSession>(`/upload/${uploadId}`)
}

function completeUpload(uploadId: string) {
  return request.post<never, UploadSession>(`/upload/${uploadId}/complete`)
}

function cancelUpload(uploadId: string) {
  return request.delete<never, boolean>(`/upload/${uploadId}`)
}

function storageKey(file: File) {
  return `${STORAGE_PREFIX}${file.name}:${file.size}:${file.lastModified}`
}

function readResumeId(file: File) {
  try {
    return localStorage.getItem(storageKey(file))
  } catch {
    return null
  }
}

function saveResumeId(file: File, uploadId: string) {
  try {
    localStorage.setItem(storageKey(file), uploadId)
  } catch {
    // 隐私模式下 localStorage 可能不可用，上传仍可继续。
  }
}

function clearResumeId(file: File) {
  try {
    localStorage.removeItem(storageKey(file))
  } catch {
    // 忽略。
  }
}

async function uploadChunkWithRetry(
  uploadId: string,
  index: number,
  chunk: Blob,
  fileName: string,
  signal?: AbortSignal,
) {
  let lastError: unknown
  for (let attempt = 0; attempt < 3; attempt += 1) {
    try {
      return await uploadChunk(uploadId, index, chunk, fileName, signal)
    } catch (error) {
      lastError = error
      if (signal?.aborted) throw error
      await new Promise((resolve) => setTimeout(resolve, 500 * (attempt + 1)))
    }
  }
  throw lastError
}

/**
 * 使用服务端分片会话上传文件。相同文件重新选择时会从已上传分片继续。
 */
export async function uploadFile(file: File, options: UploadOptions = {}): Promise<string> {
  const chunkSize = options.chunkSize ?? DEFAULT_CHUNK_SIZE
  const totalChunks = Math.max(1, Math.ceil(file.size / chunkSize))
  let session: UploadSession | null = null
  const resumeId = readResumeId(file)
  if (resumeId) {
    try {
      const existing = await uploadStatus(resumeId)
      if (existing.complete && existing.url) {
        clearResumeId(file)
        return existing.url
      }
      if (existing.fileName === file.name && existing.totalChunks === totalChunks) {
        session = existing
      }
    } catch {
      clearResumeId(file)
    }
  }
  if (!session) {
    session = await initUpload(file, chunkSize)
  }
  saveResumeId(file, session.uploadId)

  const uploaded = new Set(session.uploadedChunks)
  for (let index = 0; index < totalChunks; index += 1) {
    if (uploaded.has(index)) {
      options.onProgress?.(Math.round(((index + 1) / totalChunks) * 100))
      continue
    }
    if (options.signal?.aborted) {
      throw new DOMException('上传已取消', 'AbortError')
    }
    const start = index * chunkSize
    const chunk = file.slice(start, Math.min(start + chunkSize, file.size))
    await uploadChunkWithRetry(session.uploadId, index, chunk, file.name, options.signal)
    uploaded.add(index)
    options.onProgress?.(Math.round(((index + 1) / totalChunks) * 100))
  }

  const completed = await completeUpload(session.uploadId)
  clearResumeId(file)
  return completed.url
}

export { cancelUpload }
