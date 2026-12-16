import { wxLogin } from '@/api'
import { getToken } from '@/api/http'
import { auth, applyWxLogin, cacheWxCode, withFreshWxCode } from '@/store/auth'

/** 最近一次静默登录时间：subjectId=0 的审批人 token 也允许在 60 秒内复用，避免每个页面反复 wx.login */
let lastLoginAt = 0
const RELOGIN_GRACE_MS = 60_000

/**
 * 确保拿到「可用的访客登录态」。
 *
 * <p>小程序的身份来自静默 wx.login：第一次进来只能拿到未绑定的 token（subjectId=0），
 * 只有提交过一次预约、后端把 openid 绑到访客档案后，再登录才会带上 subjectId。
 *
 * <p>2026-12-16：可用判定改为「storage 里有 token 且（subjectId>0 或 刚登录过）」。
 * 以前只要角色里有 APP_APPROVER 就认为可用，扫过部门二维码的人（token subjectId=0）
 * 换一台手机 / 重新进小程序也不会重新登录，「我的预约」永远是空的。
 */
export async function ensureVisitorLogin(force = false): Promise<void> {
  const tokenAlive = !!getToken() && auth.kind === 'APP' && !!auth.role
  const usable = tokenAlive && (auth.subjectId > 0 || (!force && Date.now() - lastLoginAt < RELOGIN_GRACE_MS))
  if (!force && usable) {
    return
  }
  const login = await withFreshWxCode((c) => wxLogin(c))
  if (!login || !login.result) {
    throw new Error('微信登录未返回结果')
  }
  applyWxLogin(login.result)
  // mock 模式下 openid 由 code 派生，必须复用同一个 code 才能保持身份稳定
  cacheWxCode(login.code, !!login.result.mock)
  lastLoginAt = Date.now()
}

/**
 * 取当前微信的 openid（顺带完成登录）。
 *
 * <p>首次预约要把 openid 传给后端做绑定，否则「我的预约」永远查不到自己的单。
 * 登录失败时返回已缓存的 openid（可能为空），不阻塞预约提交。
 */
export async function visitorOpenid(): Promise<string> {
  try {
    await ensureVisitorLogin()
  } catch {
    // 静默失败：预约本身是公开接口，不带 openid 也能提交，只是这次不绑定
  }
  return auth.openid || ''
}
