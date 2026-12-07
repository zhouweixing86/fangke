<template>
  <div class="page-card">
    <el-alert type="info" :closable="false" show-icon class="tip">
      <template #title>部门二维码</template>
      每个部门一张长期二维码。员工用微信扫码并填写本人姓名后，获得该部门的审批身份；
      访客申请按「来访区域 → 主责部门」路由，该部门的单只有本部门已绑定的人能处理。
      不设有效期，人员调岗用「重新生成」让旧码失效。
    </el-alert>

    <el-alert v-if="hint" type="warning" :closable="false" show-icon class="tip">
      <template #title>当前显示的是「链接二维码」</template>
      {{ hint }}
    </el-alert>

    <div class="toolbar">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <span class="spacer" />
      <span class="hint">
        已绑定 0 人的部门，其区域的新申请会提示「暂无可审批人员」
      </span>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe>
      <el-table-column prop="deptName" label="部门" min-width="160" sortable />
      <el-table-column label="二维码" width="170" align="center">
        <template #default="{ row }">
          <el-image v-if="wxacodes[row.deptId]" :src="wxacodes[row.deptId]"
            :preview-src-list="[wxacodes[row.deptId]]" preview-teleported fit="contain"
            class="qr" title="点击查看大图" />
          <el-image v-else-if="row.token && images[row.token]" :src="images[row.token]"
            :preview-src-list="[images[row.token]]" preview-teleported fit="contain"
            class="qr" title="点击查看大图" />
          <span v-else class="text-muted">未生成</span>
        </template>
      </el-table-column>
      <el-table-column label="已绑定人数" width="110" align="center">
        <template #default="{ row }">
          <el-tag :type="row.bindCount > 0 ? 'success' : 'danger'" size="small">
            {{ row.bindCount }} 人
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="生成时间" width="170">
        <template #default="{ row }">{{ row.createdAt || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="!row.token" @click="copy(row)">复制链接</el-button>
          <el-button link type="warning" @click="regenerate(row)">
            {{ row.token ? '重新生成' : '生成' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import QRCode from 'qrcode'
import { listDeptQr, regenerateDeptQr, fetchDeptQrWxacode } from '@/api'
import type { DeptQrRow } from '@/api'

const rows = ref<DeptQrRow[]>([])
const images = reactive<Record<string, string>>({})
/** 小程序码（base64），有值时优先展示 */
const wxacodes = reactive<Record<number, string>>({})
const hint = ref('')
const loading = ref(false)

/** 扫码入口：小程序「绑定身份」页，token 决定绑哪个部门 */
function bindUrl(token: string) {
  const base = import.meta.env.VITE_MP_BIND_URL || `${location.origin}/bind`
  return `${base}?t=${token}`
}

async function loadWxacode(row: DeptQrRow) {
  try {
    const result = await fetchDeptQrWxacode(row.deptId)
    if (result.configured && result.imageBase64) {
      wxacodes[row.deptId] = `data:image/png;base64,${result.imageBase64}`
      return true
    }
    if (result.hint) hint.value = result.hint
  } catch {
    // 小程序码拿不到不影响链接二维码
  }
  return false
}

async function render(row: DeptQrRow) {
  if (!row.token || images[row.token]) return
  try {
    images[row.token] = await QRCode.toDataURL(bindUrl(row.token), { width: 200, margin: 1 })
  } catch {
    // 渲染失败保留「未生成」占位，不影响其它行
  }
}

async function load() {
  loading.value = true
  hint.value = ''
  try {
    rows.value = await listDeptQr()
    await Promise.all(rows.value.map(render))
    await Promise.all(rows.value.filter((r) => r.token).map(loadWxacode))
  } finally {
    loading.value = false
  }
}

async function copy(row: DeptQrRow) {
  if (!row.token) return
  try {
    await navigator.clipboard.writeText(bindUrl(row.token))
    ElMessage.success('链接已复制，可发到部门群里')
  } catch {
    ElMessage.warning('浏览器不允许直接复制，请手动截取二维码')
  }
}

async function regenerate(row: DeptQrRow) {
  const tip = row.token
    ? `重新生成后「${row.deptName}」的旧二维码立即失效，已绑定的 ${row.bindCount} 人不受影响。确认？`
    : `为「${row.deptName}」生成部门二维码？`
  await ElMessageBox.confirm(tip, row.token ? '重新生成二维码' : '生成二维码', { type: 'warning' })
  const updated = await regenerateDeptQr(row.deptId)
  if (updated.token) {
    delete images[updated.token]
  }
  ElMessage.success('已生成，请让分管处领导扫码绑定')
  await load()
}

onMounted(load)
</script>

<style scoped>
.tip {
  margin-bottom: 12px;
}

.qr {
  width: 140px;
  height: 140px;
  display: block;
  margin: 0 auto;
  cursor: zoom-in;
}
</style>
