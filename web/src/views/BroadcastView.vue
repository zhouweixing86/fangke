<template>
  <div class="page-card">
    <div class="toolbar">
      <el-tag :type="status?.active ? 'success' : 'warning'" size="large">
        {{ status?.active ? '语音播报已启用' : '语音播报未启用' }}
      </el-tag>
      <el-tag :type="status?.loginOk ? 'success' : 'danger'">
        {{ status?.loginOk ? '广播系统已连接' : '广播系统未连接' }}
      </el-tag>
      <span class="text-muted">广播服务器：{{ status?.baseUrl || '-' }}</span>
      <span class="text-muted">帐号：{{ status?.username || '-' }}</span>
      <span class="text-muted">终端：{{ terminalText }}</span>
      <span class="spacer" />
      <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
    </div>

    <el-alert v-if="status && !status.active && status.envEnabled && status.configured" type="info" :closable="false"
      show-icon style="margin-bottom: 12px"
      title="语音播报已在后台关闭（sys_config broadcast.enabled=false）：人员/车辆通行不再播报" />
    <el-alert v-else-if="status && !status.envEnabled" type="warning" :closable="false" show-icon
      title="服务器 .env 里没开 BROADCAST_ENABLED：打开并配置 BROADCAST_BASE_URL / USERNAME / PASSWORD / DEVICE_IDS 后重启服务" />
    <el-alert v-else-if="status && !status.configured" type="warning" :closable="false" show-icon
      title="广播系统未配置完整：地址 / 帐号 / 口令 / 播报终端需写在服务器 .env（口令不进数据库）" />
    <el-alert v-else-if="status?.error" type="error" :closable="false" show-icon style="margin-bottom: 12px"
      :title="`连接失败：${status.error}`" />

    <el-row :gutter="16">
      <el-col :span="12">
        <el-card shadow="never" header="播报设置">
          <el-form label-width="120px">
            <el-form-item label="总开关">
              <el-switch v-model="form.enabled" />
              <span class="text-muted" style="margin-left: 8px">关掉后人员/车辆通行都不播报</span>
            </el-form-item>
            <el-form-item label="人员通行">
              <el-switch v-model="form.personEnabled" />
              <span class="text-muted" style="margin-left: 8px">人脸 / 刷卡 / 扫码进出门时播报</span>
            </el-form-item>
            <el-form-item label="车辆通行">
              <el-switch v-model="form.vehicleEnabled" />
              <span class="text-muted" style="margin-left: 8px">车牌识别放行时播报车主姓名</span>
            </el-form-item>
            <el-form-item label="进场文案">
              <el-input v-model="form.templateIn" maxlength="60" show-word-limit
                placeholder="{姓名} 进入厂区" />
            </el-form-item>
            <el-form-item label="离场文案">
              <el-input v-model="form.templateOut" maxlength="60" show-word-limit
                placeholder="{姓名} 离开厂区" />
            </el-form-item>
            <el-form-item label="防抖秒数">
              <el-input-number v-model="form.cooldownSeconds" :min="0" :max="600" :step="5" />
              <span class="text-muted" style="margin-left: 8px">同一个人/同一辆车在窗口内只播一次</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="saving" @click="saveSettings">保存设置</el-button>
              <span class="text-muted" style="margin-left: 12px">占位符 <b>{姓名}</b> 会替换成实际人名</span>
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>

      <el-col :span="12">
        <el-card shadow="never" header="测试播报">
          <el-input v-model="testText" maxlength="60" show-word-limit placeholder="例如：张三 进入厂区" />
          <div class="toolbar" style="margin-top: 8px">
            <span class="text-muted">会在终端 {{ terminalText }} 上直接出声</span>
            <span class="spacer" />
            <el-button type="primary" :loading="testing" @click="doTest">立即播报</el-button>
          </div>
          <el-divider content-position="left">上次播报结果</el-divider>
          <el-descriptions v-if="lastTest" :column="1" border size="small">
            <el-descriptions-item label="内容">{{ lastTest.text }}</el-descriptions-item>
            <el-descriptions-item label="结果">
              <el-tag :type="lastTest.status === 1 ? 'success' : 'danger'" size="small">
                {{ lastTest.statusText }}
              </el-tag>
              <span v-if="lastTest.error" class="text-muted" style="margin-left: 8px">{{ lastTest.error }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="耗时">{{ lastTest.costMs ?? '-' }} ms</el-descriptions-item>
          </el-descriptions>
          <div v-else class="text-muted">还没有测试记录</div>

          <el-divider content-position="left">终端在线</el-divider>
          <el-table :data="status?.terminals || []" size="small" border>
            <el-table-column prop="code" label="终端编码" min-width="120" />
            <el-table-column prop="clientIp" label="IP" min-width="120" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.online ? 'success' : 'info'" size="small">
                  {{ row.online ? '在线' : '离线' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <div class="toolbar" style="margin-top: 16px">
      <span class="section-title">播报记录</span>
      <el-date-picker v-model="date" type="date" value-format="YYYY-MM-DD" placeholder="按日期"
        style="width: 160px" @change="loadLogs" />
      <el-tag type="success" size="small">成功 {{ stats['1'] || 0 }}</el-tag>
      <el-tag type="danger" size="small">失败 {{ stats['2'] || 0 }}</el-tag>
      <span class="spacer" />
      <el-button size="small" :icon="Refresh" :loading="logsLoading" @click="loadLogs">刷新</el-button>
    </div>
    <el-table :data="logs" border size="small" max-height="440" v-loading="logsLoading">
      <el-table-column prop="createdAt" label="时间" width="165" />
      <el-table-column prop="bizText" label="类型" width="70" />
      <el-table-column prop="directionText" label="方向" width="70" />
      <el-table-column label="人员 / 车牌" min-width="140">
        <template #default="{ row }">
          {{ row.personName || '-' }}<span v-if="row.plateNo" class="text-muted">（{{ row.plateNo }}）</span>
        </template>
      </el-table-column>
      <el-table-column prop="text" label="播报内容" min-width="200" show-overflow-tooltip />
      <el-table-column label="结果" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : row.status === 3 ? 'info' : 'danger'" size="small">
            {{ row.statusText }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="耗时" width="90">
        <template #default="{ row }">{{ row.costMs == null ? '-' : `${row.costMs} ms` }}</template>
      </el-table-column>
      <el-table-column prop="error" label="失败原因" min-width="180" show-overflow-tooltip />
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  broadcastLogs,
  broadcastSaveSettings,
  broadcastStats,
  broadcastStatus,
  broadcastTest
} from '@/api'
import type { BroadcastLogRow, BroadcastStatus } from '@/api/types'

const status = ref<BroadcastStatus | null>(null)
const logs = ref<BroadcastLogRow[]>([])
const stats = ref<Record<string, number>>({})
const lastTest = ref<BroadcastLogRow | null>(null)
const loading = ref(false)
const logsLoading = ref(false)
const saving = ref(false)
const testing = ref(false)
const date = ref(today())
const testText = ref('系统测试播报')

const form = ref({
  enabled: true,
  personEnabled: true,
  vehicleEnabled: true,
  templateIn: '{姓名} 进入厂区',
  templateOut: '{姓名} 离开厂区',
  cooldownSeconds: 10
})

const terminalText = computed(() => {
  const list = status.value?.terminals || []
  if (!list.length) {
    return status.value?.deviceIds || '-'
  }
  return list.map((t) => `${t.code}${t.online ? '' : '(离线)'}`).join('、')
})

function today(): string {
  const now = new Date()
  const month = `${now.getMonth() + 1}`.padStart(2, '0')
  const day = `${now.getDate()}`.padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

async function loadAll() {
  loading.value = true
  try {
    status.value = await broadcastStatus()
    const s = status.value
    form.value = {
      enabled: s.active,
      personEnabled: s.personEnabled,
      vehicleEnabled: s.vehicleEnabled,
      templateIn: s.templateIn,
      templateOut: s.templateOut,
      cooldownSeconds: s.cooldownSeconds
    }
    await loadLogs()
  } finally {
    loading.value = false
  }
}

async function loadLogs() {
  logsLoading.value = true
  try {
    logs.value = await broadcastLogs(date.value, 100)
    stats.value = await broadcastStats(date.value)
  } finally {
    logsLoading.value = false
  }
}

async function saveSettings() {
  saving.value = true
  try {
    await broadcastSaveSettings({ ...form.value })
    ElMessage.success('已保存')
    await loadAll()
  } finally {
    saving.value = false
  }
}

async function doTest() {
  const text = testText.value.trim()
  if (!text) {
    ElMessage.warning('请填写播报内容')
    return
  }
  testing.value = true
  try {
    lastTest.value = await broadcastTest(text)
    if (lastTest.value?.status === 1) {
      ElMessage.success('播报成功')
    } else {
      ElMessage.error(lastTest.value?.error || '播报失败')
    }
    await loadLogs()
  } finally {
    testing.value = false
  }
}

onMounted(loadAll)
</script>
