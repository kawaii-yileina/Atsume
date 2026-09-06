import axios from 'axios'
import { message } from 'ant-design-vue'

/**
 * axios 统一实例：组件内禁止直接 import axios（编码要求 §5.3）
 * 统一解包后端 BaseResponse{code,data,message}；非 0 弹错误提示并 reject
 */
const request = axios.create({
  baseURL: '/api',
  timeout: 15000,
  withCredentials: true,
})

// 后端通用返回体类型
export interface BaseResponse<T> {
  code: number
  data: T
  message: string
}

request.interceptors.request.use((config) => config)

request.interceptors.response.use(
  (response) => {
    const res = response.data as BaseResponse<unknown>
    // 兼容文件流等非标准返回
    if (res && typeof res.code === 'number') {
      if (res.code !== 0) {
        message.error(res.message || '请求失败')
        return Promise.reject(new Error(res.message))
      }
      return res.data as never
    }
    return response.data
  },
  (error) => {
    // 网络层错误统一提示（不含堆栈信息，遵循安全要求）
    message.error('网络异常，请稍后重试')
    return Promise.reject(error)
  },
)

export default request
