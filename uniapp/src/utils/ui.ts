/** 跨端 UI 小工具：三端统一用 uni 的 API，避免各端差异散落在页面里。 */

export function showToast(title: string) {
  uni.showToast({ title, icon: 'none', duration: 2200 })
}

/* ---------------- 一次性订阅额度累积 ---------------- */

/**
 * 微信「一次性订阅」的额度规则：**一次授权 = 一条消息额度**。
 *
 * <p>用户首次授权时勾选「总是保持以上选择，不再询问」之后，再次调用
 * {@code requestSubscribeMessage} 不再弹窗，并且会**再累加一条额度**。
 * 所以只要在用户每次进入相关页面时静默调一次，额度就能持续累积，
 * 实际效果接近长期订阅。
 *
 * <p>但如果用户没勾「总是保持」，每次调用都会弹窗——那就是骚扰。
 * 所以这里只在「上一次返回过 accept」的模板上做静默累积：
 * 用户明确同意过，我们才敢在后台反复调。
 */
const SUB_ACCEPT_KEY = 'wx_sub_accepted'
const SUB_LAST_KEY = 'wx_sub_last_ts'
/** 同一模板两次静默累积至少间隔 10 分钟，避免疯狂调用。 */
const SUB_MIN_INTERVAL_MS = 10 * 60 * 1000

function readAccepted(): Record<string, boolean> {
  const raw = uni.getStorageSync(SUB_ACCEPT_KEY)
  return raw && typeof raw === 'object' ? (raw as Record<string, boolean>) : {}
}

function writeAccepted(map: Record<string, boolean>) {
  uni.setStorageSync(SUB_ACCEPT_KEY, map)
}

/** 记录一次授权结果：accept 才继续累积，reject/ban 立刻停。 */
export function markSubscribeResult(tmplId: string, result?: string) {
  if (!tmplId) {
    return
  }
  const map = readAccepted()
  if (result === 'accept') {
    map[tmplId] = true
  } else if (result === 'reject' || result === 'ban') {
    delete map[tmplId]
  }
  writeAccepted(map)
}

/** 该模板是否已被用户长期同意（可安全静默累积）。 */
export function isSubscribeAccepted(tmplId: string): boolean {
  return !!readAccepted()[tmplId]
}

/**
 * 请求一次一次性订阅授权（2026-12-16）：**必须在用户点击的事件处理函数里直接调用**。
 *
 * <p>微信的一次性订阅规则是「一次授权 = 一条可下发额度」，额度用完必须用户再点一次。
 * 之前页面在 onShow 里静默调 requestSubscribeMessage 补额度（accumulateSubscribe），
 * 但微信只接受用户点击触发的调用，静默调用会直接失败 —— 所以收完第一条就再也收不到了。
 * 现在改成页面顶部常驻一个可点的「开启/续订微信提醒」条，每点一次 success=accept 就 +1 条额度。
 *
 * @returns accept / reject / ban / fail / unsupported
 */
export function requestOneSubscribe(tmplId: string): Promise<string> {
  if (!tmplId) return Promise.resolve('unsupported')
  // #ifdef MP-WEIXIN
  return new Promise((resolve) => {
    uni.requestSubscribeMessage({
      tmplIds: [tmplId],
      success: (res: Record<string, string>) => resolve(String(res?.[tmplId] || '')),
      fail: () => resolve('fail')
    })
  })
  // #endif
  // #ifndef MP-WEIXIN
  return Promise.resolve('unsupported')
  // #endif
}

/**
 * 静默累积额度：只对已同意过的模板调用，不弹窗、失败静默。
 *
 * <p>由页面 onShow 调用，无需用户点击。
 */
export function accumulateSubscribe(tmplIds: string[]) {
  // #ifdef MP-WEIXIN
  const ids = (tmplIds || []).filter((id) => id && isSubscribeAccepted(id))
  if (ids.length === 0) {
    return
  }
  const now = Date.now()
  const last = Number(uni.getStorageSync(SUB_LAST_KEY) || 0)
  if (now - last < SUB_MIN_INTERVAL_MS) {
    return
  }
  uni.setStorageSync(SUB_LAST_KEY, now)
  uni.requestSubscribeMessage({
    tmplIds: ids,
    success: (res: Record<string, string>) => {
      ids.forEach((id) => markSubscribeResult(id, res?.[id]))
    },
    // 失败（未勾选总是保持、被禁用等）静默忽略，不影响页面
    fail: () => undefined
  })
  // #endif
}

export function showLoading(title = '加载中') {
  uni.showLoading({ title, mask: true })
}

export function hideLoading() {
  uni.hideLoading()
}

/** 二次确认，返回是否点击了确定 */
export function confirm(content: string, title = '提示'): Promise<boolean> {
  return new Promise((resolve) => {
    uni.showModal({
      title,
      content,
      success: (res) => resolve(!!res.confirm),
      fail: () => resolve(false)
    })
  })
}

/** 只有确定按钮的提示 */
export function alert(content: string, title = '提示'): Promise<void> {
  return new Promise((resolve) => {
    uni.showModal({
      title,
      content,
      showCancel: false,
      success: () => resolve(),
      fail: () => resolve()
    })
  })
}

/** 多张图片预览（通行抓拍等） */
export function previewImages(urls: string[], current?: string) {
  if (!urls.length) return
  uni.previewImage({ urls, current: current || urls[0] })
}

/** 扫码：APP/小程序用原生扫码，H5 返回 null 由页面回退到手动输入 */
export function scanCode(): Promise<string | null> {
  return new Promise((resolve) => {
    // #ifdef H5
    resolve(null)
    // #endif
    // #ifndef H5
    uni.scanCode({
      success: (res) => resolve(res.result || null),
      fail: () => resolve(null)
    })
    // #endif
  })
}
