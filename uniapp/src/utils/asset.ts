import { API_BASE } from '@/api/http'

/**
 * 界面素材绝对地址（小程序里 <image src> 必须是完整 URL）。
 *
 * <p>与管理端共用同一套资源：管理端换 Logo 后小程序跟着换。
 */
export function assetUrl(slot: string, version = ''): string {
  const base = API_BASE || ''
  return `${base}/api/public/asset/${slot}${version ? `?v=${version}` : ''}`
}
