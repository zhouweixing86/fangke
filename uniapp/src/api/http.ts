import { showToast } from '@/utils/ui'

/** H5 默认走 /api 代理；小程序/APP 构建时用 VITE_API_BASE 指定后端绝对地址。 */
const BASE = import.meta.env.VITE_API_BASE || ''

/** 供 uni.uploadFile 等原生上传使用（axios 实例之外） */
export const API_BASE = BASE

const TOKEN_KEY = 'fk_token'
const USER_KEY = 'fk_user'

export function getToken(): string {
  return uni.getStorageSync(TOKEN_KEY) || ''
}

let unauthorizedHandler: (() => void) | null = null

/** 401 时的回调（由 store/auth 注册：清内存里的登录态，避免 storage 清了、auth.token 还在导致不再重新登录）。 */
export function setUnauthorizedHandler(handler: () => void) {
  unauthorizedHandler = handler
}

export function setToken(token: string) {
  uni.setStorageSync(TOKEN_KEY, token)
}

export function getStoredUser<T>(): T | null {
  const raw = uni.getStorageSync(USER_KEY)
  if (!raw) return null
  try {
    return typeof raw === 'string' ? (JSON.parse(raw) as T) : (raw as T)
  } catch {
    return null
  }
}

export function setStoredUser(user: unknown) {
  uni.setStorageSync(USER_KEY, JSON.stringify(user))
}

export function clearAuth() {
  uni.removeStorageSync(TOKEN_KEY)
  uni.removeStorageSync(USER_KEY)
}

function buildUrl(path: string): string {
  if (path.startsWith('http')) return path
  return BASE + (path.startsWith('/api') ? path : '/api' + path)
}

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE'

export interface RequestOptions {
  /** 静默模式：失败时不弹 toast（用于后台静默登录等不需要打扰用户的请求） */
  silent?: boolean
}

export function request<T>(method: Method, path: string, data?: unknown,
  options?: RequestOptions): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const header: Record<string, string> = { 'Content-Type': 'application/json' }
    const token = getToken()
    if (token) header.Authorization = 'Bearer ' + token

    uni.request({
      url: buildUrl(path),
      method,
      data: data as any,
      header,
      success: (res) => {
        const status = res.statusCode
        if (status === 401) {
          clearAuth()
          if (unauthorizedHandler) unauthorizedHandler()
          // #ifndef MP-WEIXIN
          uni.reLaunch({ url: '/pages/login/login' })
          // #endif
          // #ifdef MP-WEIXIN
          // 小程序没有登录页（pages.json 里只有 H5 管理端才有）：静默重登交给页面的 ensureVisitorLogin
          // #endif
          reject(new Error('登录已过期'))
          return
        }
        const body = res.data as any
        if (body && typeof body === 'object' && 'code' in body) {
          if (body.code === 0) {
            resolve(body.data as T)
          } else {
            if (!options?.silent) showToast(body.message || '请求失败')
            reject(new Error(body.message || '请求失败'))
          }
          return
        }
        if (status >= 200 && status < 300) {
          resolve(body as T)
        } else {
          if (!options?.silent) showToast('请求失败(' + status + ')')
          reject(new Error('HTTP ' + status))
        }
      },
      fail: (err) => {
        const msg = String((err as any)?.errMsg || '')
        if (options?.silent) {
          // 静默请求（如首页自动登录）失败不打扰用户，页面自己决定要不要提示
        } else if (msg.indexOf('url not in domain list') >= 0) {
          // 真机上的开发版/体验版默认校验域名；用 IP + HTTP 测试时必须先「打开调试」
          showToast('域名未配置：请点右上角 ··· → 打开调试后重进')
        } else {
          showToast('网络异常，请检查后端地址')
        }
        reject(new Error(msg || '网络异常'))
      }
    })
  })
}

export const get = <T>(path: string, params?: Record<string, unknown>, options?: RequestOptions) => {
  const query = params
    ? '?' +
      Object.entries(params)
        .filter(([, v]) => v !== undefined && v !== null && v !== '')
        .map(([k, v]) => encodeURIComponent(k) + '=' + encodeURIComponent(String(v)))
        .join('&')
    : ''
  return request<T>('GET', path + (query === '?' ? '' : query), undefined, options)
}
export const post = <T>(path: string, data?: unknown, options?: RequestOptions) =>
  request<T>('POST', path, data, options)
export const put = <T>(path: string, data?: unknown, options?: RequestOptions) =>
  request<T>('PUT', path, data, options)
export const del = <T>(path: string, options?: RequestOptions) =>
  request<T>('DELETE', path, undefined, options)
