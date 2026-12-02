<template>
  <el-container class="layout">
    <el-aside :width="collapsed ? '64px' : navWidth + 'px'" class="aside"
      :class="{ 'is-collapsed': collapsed }" :style="navStyle">
      <div v-if="!collapsed" class="brand" title="点击 Logo 可更换" @click="pickLogo">
        <div class="brand-org">{{ PLATFORM_ORG }}</div>
        <div class="brand-name">{{ PLATFORM_SUFFIX }}</div>
        <!-- Logo 占位：没上传时也保留位置与尺寸，点击即选图 -->
        <div class="brand-logo">
          <img v-if="logoUrl" :src="logoUrl" alt="logo" />
          <span v-else class="brand-logo-ph">点击上传 Logo</span>
        </div>
      </div>
      <div v-else class="brand small" title="点击 Logo 可更换" @click="pickLogo">
        <div class="brand-logo">
          <img v-if="logoUrl" :src="logoUrl" alt="logo" />
          <span v-else class="brand-logo-ph">Logo</span>
        </div>
      </div>
      <el-menu :default-active="activeMenu" :default-openeds="openedGroups" router unique-opened
        :collapse="collapsed" :collapse-transition="false" class="nav-menu"
        background-color="transparent" text-color="#e8eaed" active-text-color="#409eff">
        <template v-for="node in visibleMenu" :key="node.key || node.path">
          <el-sub-menu v-if="node.children" :index="node.key!">
            <template #title>
              <el-icon><component :is="node.icon" /></el-icon>
              <span>{{ node.title }}</span>
            </template>
            <el-menu-item v-for="child in node.children" :key="child.path" :index="child.path!">
              <el-icon><component :is="child.icon" /></el-icon>
              <span>{{ child.title }}</span>
            </el-menu-item>
          </el-sub-menu>
          <el-menu-item v-else :index="node.path!">
            <el-icon><component :is="node.icon" /></el-icon>
            <span>{{ node.title }}</span>
          </el-menu-item>
        </template>
      </el-menu>
      <div class="nav-foot" :title="collapsed ? '展开侧边栏' : '收起侧边栏'" @click="toggleCollapse">
        <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
        <span v-if="!collapsed">收起侧边栏</span>
      </div>
      <div v-if="!collapsed" class="nav-resizer" title="拖动调整宽度" @mousedown.prevent="startResize" />
    </el-aside>
    <input ref="logoInput" type="file" accept="image/*" class="hidden-file" @change="onLogoPicked" />
    <input ref="navBgInput" type="file" accept="image/*" class="hidden-file" @change="onNavBgPicked" />
    <el-container>
      <el-header class="header">
        <el-icon class="icon-btn" :title="collapsed ? '展开侧边栏' : '收起侧边栏'" @click="toggleCollapse">
          <Expand v-if="collapsed" />
          <Fold v-else />
        </el-icon>
        <span class="page-title">{{ route.meta.title }}</span>
        <span class="spacer" />
        <el-popover v-model:visible="appearanceVisible" placement="bottom-end" :width="320" trigger="click">
          <template #reference>
            <span class="settings-btn" title="界面设置：侧边栏宽度、透明度、背景图、Logo">
              <el-icon :size="16"><Setting /></el-icon>
              <span>界面设置</span>
            </span>
          </template>
          <div class="appearance">
            <div class="ap-title">界面设置</div>
            <div class="ap-row">
              <span class="ap-label">侧边栏宽度</span>
              <el-slider v-model="navWidth" :min="160" :max="360" :step="4" size="small"
                @change="saveNavWidth" />
            </div>
            <div class="ap-row">
              <span class="ap-label">背景透明度</span>
              <el-slider v-model="navOpacity" :min="0" :max="100" size="small"
                @change="saveNavOpacity" />
            </div>
            <div class="ap-actions">
              <el-button size="small" @click="pickNavBg">更换侧边栏背景</el-button>
              <el-button size="small" @click="resetNavBg">恢复默认背景</el-button>
            </div>
            <div class="ap-actions">
              <el-button size="small" @click="pickLogo">更换 Logo</el-button>
              <el-button size="small" @click="resetLogo">恢复默认 Logo</el-button>
            </div>
            <div class="ap-tip">宽度、透明度会自动记住；背景图与 Logo 保存后对所有人生效</div>
          </div>
        </el-popover>
        <el-popover v-model:visible="msgVisible" placement="bottom-end" :width="380" trigger="click"
          @show="loadMessages">
          <template #reference>
            <span class="bell" title="我的消息（审批抄送等）">
              <el-badge :value="unread" :hidden="unread === 0" :max="99">
                <el-icon :size="18"><Bell /></el-icon>
              </el-badge>
            </span>
          </template>
          <div class="msg-head">
            <span>我的消息</span>
            <el-button link type="primary" size="small" :disabled="unread === 0" @click="markAllRead">
              全部已读
            </el-button>
          </div>
          <div v-if="messages.length === 0" class="msg-empty">暂无消息</div>
          <div v-for="m in messages" :key="m.id" class="msg-item" :class="{ unread: !m.read }"
            @click="openMessage(m)">
            <div class="msg-title">{{ m.title }}</div>
            <div class="msg-content">{{ m.content }}</div>
            <div class="msg-time">{{ m.createdAt }}</div>
          </div>
        </el-popover>
        <el-tag v-for="role in auth.roles" :key="role" size="small" type="info" class="role-tag">
          {{ roleLabel(role) }}
        </el-tag>
        <el-dropdown @command="onCommand">
          <span class="user">
            {{ auth.displayName }}
            <el-icon><ArrowDown /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="password">修改密码</el-dropdown-item>
              <el-dropdown-item command="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>
      <el-main class="main">
        <router-view />
        <IcpFooter />
      </el-main>
    </el-container>

    <el-dialog v-model="passwordVisible" title="修改密码" width="460px">
      <el-form label-width="90px">
        <el-form-item label="原密码">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="passwordForm.newPassword" type="password" show-password
            placeholder="8~64 位，必须含字母和数字" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="passwordForm.confirmPassword" type="password" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="passwordVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSaving" @click="submitPassword">确定</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Expand, Fold, Setting } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import IcpFooter from '@/components/IcpFooter.vue'
import {
  changeOwnPassword,
  getAssetInfo,
  listMyNotifications,
  myUnreadCount,
  publicAssetUrl,
  readAllMyNotifications,
  readMyNotification,
  resetAsset,
  uploadAsset
} from '@/api'
import type { MyNotification } from '@/api/types'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

/* ---------------- 平台名称 / 侧边栏外观 ---------------- */

/** 平台名称：单位名称与「安全管理智慧平台」分两行显示（2026-12-02 甲方要求）。 */
const PLATFORM_ORG = '粮储黑龙江局二三五处'
const PLATFORM_SUFFIX = '安全管理智慧平台'
const PLATFORM_NAME = PLATFORM_ORG + PLATFORM_SUFFIX

const NAV_WIDTH_KEY = 'ui.nav-width'
const NAV_OPACITY_KEY = 'ui.nav-opacity'
const NAV_COLLAPSED_KEY = 'ui.nav-collapsed'

const navWidth = ref(Number(localStorage.getItem(NAV_WIDTH_KEY)) || 210)
const navOpacity = ref(localStorage.getItem(NAV_OPACITY_KEY) === null
  ? 92 : Number(localStorage.getItem(NAV_OPACITY_KEY)))
const collapsed = ref(localStorage.getItem(NAV_COLLAPSED_KEY) === '1')
const appearanceVisible = ref(false)
const logoUrl = ref('')
const navBgUrl = ref('')
const logoInput = ref<HTMLInputElement>()
const navBgInput = ref<HTMLInputElement>()

const navStyle = computed(() => ({
  backgroundColor: `rgba(31, 45, 61, ${navOpacity.value / 100})`,
  backgroundImage: navBgUrl.value ? `url('${navBgUrl.value}')` : undefined,
  backgroundSize: 'cover',
  backgroundPosition: 'center'
}))

function saveNavWidth() {
  localStorage.setItem(NAV_WIDTH_KEY, String(navWidth.value))
}

function saveNavOpacity() {
  localStorage.setItem(NAV_OPACITY_KEY, String(navOpacity.value))
}

function toggleCollapse() {
  collapsed.value = !collapsed.value
  localStorage.setItem(NAV_COLLAPSED_KEY, collapsed.value ? '1' : '0')
}

/** 拖动右侧分隔条调整宽度，松手即保存。 */
function startResize(e: MouseEvent) {
  const startX = e.clientX
  const startW = navWidth.value
  const onMove = (ev: MouseEvent) => {
    navWidth.value = Math.min(360, Math.max(160, startW + (ev.clientX - startX)))
  }
  const onUp = () => {
    saveNavWidth()
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

async function loadAssets() {
  try {
    const [logo, nav] = await Promise.all([getAssetInfo('logo'), getAssetInfo('nav-bg')])
    logoUrl.value = logo.configured ? publicAssetUrl('logo', logo.version) : ''
    navBgUrl.value = nav.configured ? publicAssetUrl('nav-bg', nav.version) : ''
  } catch {
    // 未配置或无权限都不影响使用默认样式
  }
}

function pickLogo() {
  logoInput.value?.click()
}

function pickNavBg() {
  navBgInput.value?.click()
}

function readBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.readAsDataURL(file)
  })
}

async function uploadSlot(input: HTMLInputElement | undefined, slot: 'logo' | 'nav-bg') {
  const file = input?.files?.[0]
  if (input) {
    input.value = ''
  }
  if (!file) {
    return
  }
  if (file.size > 4 * 1024 * 1024) {
    ElMessage.warning('图片不能超过 4MB')
    return
  }
  try {
    const base64 = await readBase64(file)
    const info = await uploadAsset(slot, file.type || 'image/jpeg', base64)
    const url = publicAssetUrl(slot, info.version || String(Date.now()))
    if (slot === 'logo') {
      logoUrl.value = url
    } else {
      navBgUrl.value = url
    }
    ElMessage.success('已更换，刷新页面也生效')
  } catch (error) {
    ElMessage.error((error as Error).message || '上传失败')
  }
}

function onLogoPicked(e: Event) {
  void uploadSlot(e.target as HTMLInputElement, 'logo')
}

function onNavBgPicked(e: Event) {
  void uploadSlot(e.target as HTMLInputElement, 'nav-bg')
}

async function resetLogo() {
  await resetAsset('logo')
  logoUrl.value = ''
  ElMessage.success('已恢复默认 Logo')
}

async function resetNavBg() {
  await resetAsset('nav-bg')
  navBgUrl.value = ''
  ElMessage.success('已恢复默认背景')
}

interface MenuItem {
  path: string
  title: string
  icon: string
  /** C-73：页面权限码；ADMIN 全量，其他角色按 sys_role.perms 显示 */
  perm: string
  key?: string
  children?: undefined
}

/** C-78：菜单按业务分组，避免左侧一长串 */
interface MenuGroup {
  key: string
  title: string
  icon: string
  children: MenuItem[]
  path?: undefined
  perm?: undefined
}

type MenuNode = MenuItem | MenuGroup

const menuTree: MenuNode[] = [
  {
    key: 'visit',
    title: '访客与通行',
    icon: 'Postcard',
    children: [
      { path: '/visit', title: '来访登记', icon: 'Postcard', perm: 'visit:read' },
      { path: '/dict', title: '基础字典', icon: 'Collection', perm: 'visit:read' },
      { path: '/appointments', title: '预约查询', icon: 'Calendar', perm: 'appointment:read' },
      { path: '/safety', title: '安全须知', icon: 'Warning', perm: 'visit:read' },
      { path: '/events', title: '通行记录', icon: 'Document', perm: 'event:read' },
      { path: '/blacklist', title: '黑名单', icon: 'CircleClose', perm: 'blacklist:read' }
    ]
  },
  {
    key: 'base',
    title: '基础资料',
    icon: 'OfficeBuilding',
    children: [
      { path: '/employees', title: '员工管理', icon: 'User', perm: 'employee:read' },
      { path: '/depts', title: '部门管理', icon: 'OfficeBuilding', perm: 'dept:read' },
      { path: '/gates', title: '门点管理', icon: 'Place', perm: 'gate:read' },
      { path: '/devices', title: '设备管理', icon: 'Cpu', perm: 'device:read' },
      { path: '/vehicle-mqtt', title: '车闸对接', icon: 'Connection', perm: 'device:read' },
      { path: '/broadcast', title: '语音播报', icon: 'Microphone', perm: 'device:read' }
    ]
  },
  {
    key: 'approval',
    title: '审批与身份',
    icon: 'Setting',
    children: [
      { path: '/approval-config', title: '审批配置', icon: 'Setting', perm: 'approval:read' },
      { path: '/approval-ledger', title: '审批台账', icon: 'Tickets', perm: 'approval:read' },
      { path: '/role-qr', title: '部门二维码', icon: 'Grid', perm: 'user:read' },
      { path: '/wx-bindings', title: '微信身份', icon: 'Avatar', perm: 'user:read' }
    ]
  },
  {
    key: 'security',
    title: '权限与审计',
    icon: 'Lock',
    children: [
      { path: '/users', title: '账号管理', icon: 'Avatar', perm: 'user:read' },
      { path: '/audit', title: '审计日志', icon: 'Tickets', perm: 'audit:read' }
    ]
  },
  {
    key: 'report',
    title: '报表与运维',
    icon: 'DataAnalysis',
    children: [
      { path: '/report', title: '报表统计', icon: 'DataAnalysis', perm: 'report:read' },
      { path: '/batches', title: '下发批次', icon: 'Upload', perm: 'batch:read' },
      { path: '/ops', title: '运维中心', icon: 'SetUp', perm: 'ops:read' }
    ]
  }
]

/** 只保留有权限的节点；空分组自动隐藏 */
const visibleMenu = computed<MenuNode[]>(() =>
  menuTree
    .map((node) => {
      if (!node.children) return node
      const children = node.children.filter((child) => auth.hasPerm(child.perm))
      return { ...node, children }
    })
    .filter((node) => (node.children ? node.children.length > 0 : auth.hasPerm((node as MenuItem).perm)))
)

const activeMenu = computed(() => (route.path === '' ? '/' : route.path))

/** 刷新时自动展开当前页所在分组 */
const openedGroups = computed(() =>
  visibleMenu.value
    .filter((node) => node.children?.some((child) => child.path === activeMenu.value))
    .map((node) => node.key!)
)

function roleLabel(role: string) {
  if (role === 'ADMIN') return '系统管理员'
  if (role === 'GUARD') return '保安'
  if (role === 'VISITOR_ADMIN') return '访客管理员'
  return role
}

const passwordVisible = ref(false)
const passwordSaving = ref(false)
const passwordForm = ref({ oldPassword: '', newPassword: '', confirmPassword: '' })

/* ---------------- 我的消息（审批抄送） ---------------- */
const msgVisible = ref(false)
const unread = ref(0)
const messages = ref<MyNotification[]>([])
let unreadTimer: number | undefined

async function loadUnread() {
  try {
    const result = await myUnreadCount()
    unread.value = result.unread
  } catch {
    // 消息铃铛失败不影响主流程
  }
}

async function loadMessages() {
  const result = await listMyNotifications({ page: 1, size: 20 })
  messages.value = result.list
  await loadUnread()
}

async function markAllRead() {
  await readAllMyNotifications()
  messages.value = messages.value.map((m) => ({ ...m, read: true }))
  unread.value = 0
}

async function openMessage(message: MyNotification) {
  if (!message.read) {
    try {
      await readMyNotification(message.id)
      message.read = true
      unread.value = Math.max(0, unread.value - 1)
    } catch {
      // 已读失败不阻断跳转
    }
  }
  msgVisible.value = false
  if (message.bizNo) {
    router.push({ path: '/appointments', query: { keyword: message.bizNo } })
  }
}

onMounted(() => {
  loadUnread()
  void loadAssets()
  unreadTimer = window.setInterval(loadUnread, 60_000)
})

onUnmounted(() => {
  if (unreadTimer) {
    window.clearInterval(unreadTimer)
  }
})

async function onCommand(command: string) {
  if (command === 'password') {
    passwordForm.value = { oldPassword: '', newPassword: '', confirmPassword: '' }
    passwordVisible.value = true
    return
  }
  if (command === 'logout') {
    await ElMessageBox.confirm('确认退出登录？', '提示', { type: 'warning' })
    auth.logout()
    router.replace('/login')
  }
}

async function submitPassword() {
  const form = passwordForm.value
  if (!form.oldPassword || !form.newPassword) {
    ElMessage.warning('请填写原密码与新密码')
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  passwordSaving.value = true
  try {
    await changeOwnPassword(form.oldPassword, form.newPassword)
    ElMessage.success('密码已修改，请用新密码重新登录')
    passwordVisible.value = false
    auth.logout()
    router.replace('/login')
  } finally {
    passwordSaving.value = false
  }
}
</script>

<style scoped>
.layout {
  height: 100%;
}

.aside {
  position: relative;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  /* 毛玻璃：背景图 + 半透明底色，模糊下层内容 */
  backdrop-filter: blur(14px) saturate(1.2);
  -webkit-backdrop-filter: blur(14px) saturate(1.2);
  border-right: 1px solid rgba(255, 255, 255, 0.12);
  transition: width 0.12s ease;
}

/* 顶部：单位名称两行 + Logo 占位 */
.brand {
  padding: 12px 10px 14px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
  cursor: pointer;
  text-align: center;
  color: #fff;
}

.brand.small {
  padding: 12px 6px;
}

.brand-org {
  font-size: 13px;
  line-height: 1.4;
  letter-spacing: 0.5px;
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.5);
}

.brand-name {
  font-size: 15px;
  font-weight: 700;
  line-height: 1.4;
  margin-bottom: 10px;
  letter-spacing: 0.5px;
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.5);
}

.brand-logo {
  height: 84px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px dashed rgba(255, 255, 255, 0.45);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.08);
  padding: 6px;
}

.brand.small .brand-logo {
  height: 44px;
  border-radius: 6px;
}

.brand-logo img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}

.brand-logo-ph {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.75);
  line-height: 1.4;
}

/* 底部：折叠/展开 */
.nav-foot {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 40px;
  color: rgba(255, 255, 255, 0.8);
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  cursor: pointer;
  font-size: 13px;
  flex: none;
}

.nav-foot:hover {
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
}

.nav-menu {
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
  border-right: none;
  background: transparent !important;
}

/* 菜单项本身也半透明，才能透出背景图 */
.nav-menu :deep(.el-menu-item),
.nav-menu :deep(.el-sub-menu__title) {
  background-color: rgba(0, 0, 0, 0.08);
}

.nav-menu :deep(.el-menu-item:hover),
.nav-menu :deep(.el-sub-menu__title:hover) {
  background-color: rgba(255, 255, 255, 0.12);
}

.nav-resizer {
  position: absolute;
  top: 0;
  right: 0;
  width: 6px;
  height: 100%;
  cursor: col-resize;
  z-index: 10;
}

.nav-resizer:hover {
  background: rgba(64, 158, 255, 0.5);
}

.hidden-file {
  display: none;
}

.icon-btn {
  display: inline-flex;
  align-items: center;
  padding: 0 8px;
  cursor: pointer;
  color: #606266;
}

.icon-btn:hover {
  color: #409eff;
}

.settings-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  margin-right: 10px;
  padding: 4px 10px;
  border-radius: 16px;
  font-size: 13px;
  color: #5a6472;
  background: rgba(255, 255, 255, 0.7);
  border: 1px solid rgba(0, 0, 0, 0.08);
  cursor: pointer;
}

.settings-btn:hover {
  color: #409eff;
  border-color: rgba(64, 158, 255, 0.5);
  background: rgba(236, 245, 255, 0.9);
}

.appearance .ap-title {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 8px;
}

.appearance .ap-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 4px;
}

.appearance .ap-label {
  width: 84px;
  font-size: 13px;
  color: #606266;
  flex: none;
}

.appearance .ap-row :deep(.el-slider) {
  flex: 1;
}

.appearance .ap-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}

.appearance .ap-tip {
  margin-top: 10px;
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
}

.header {
  display: flex;
  align-items: center;
  height: 56px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.6);
  /* 毛玻璃顶栏 */
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(12px) saturate(1.3);
  -webkit-backdrop-filter: blur(12px) saturate(1.3);
}

.page-title {
  font-size: 15px;
  font-weight: 600;
}

.spacer {
  flex: 1;
}

.role-tag {
  margin-right: 8px;
}

.bell {
  cursor: pointer;
  margin-right: 16px;
  display: inline-flex;
  align-items: center;
  color: #606266;
}

.msg-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.msg-empty {
  padding: 18px 0;
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.msg-item {
  padding: 8px 4px;
  border-bottom: 1px dashed var(--el-border-color-lighter);
  cursor: pointer;
}

.msg-item:hover {
  background: var(--el-fill-color-light);
}

.msg-item.unread .msg-title::before {
  content: '';
  display: inline-block;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--el-color-danger);
  margin-right: 6px;
  vertical-align: middle;
}

.msg-title {
  font-size: 13px;
  font-weight: 600;
}

.msg-content {
  font-size: 12px;
  color: var(--el-text-color-regular);
  margin: 2px 0;
  line-height: 1.5;
}

.msg-time {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.user {
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: #303133;
}

.main {
  /* 透明：露出 body 的渐变底，毛玻璃才有层次 */
  background: transparent;
  padding: 16px;
  /* 内容再少也铺满可视区，避免只有一行数据时整块被压扁 */
  min-height: calc(100vh - 56px);
  box-sizing: border-box;
}
</style>
