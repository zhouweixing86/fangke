/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 小程序扫码绑定的落地地址（角色二维码内容前缀），正式环境换成备案域名 */
  readonly VITE_MP_BIND_URL?: string
  /** ICP 备案号（如 黑ICP备2026XXXXXX号-1），留空则不展示 */
  readonly VITE_ICP_BEIAN?: string
  /** 公安联网备案号（如 黑公网安备2311XXXXXXXXXX号），留空则不展示 */
  readonly VITE_POLICE_BEIAN?: string
}

declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<{}, {}, any>
  export default component
}
