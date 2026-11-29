<template>
  <div class="page-card">
    <div class="head">
      <div>
        <div class="title">{{ data?.title || '二三五处安全作业“十个必须”' }}</div>
        <div class="sub text-muted">
          更新日期 {{ data?.updatedAt || '-' }} · 共 {{ rows.length }} 条
          <span v-if="loading"> · 加载中…</span>
          <span v-if="dirty" class="dirty"> · 有未保存的修改</span>
        </div>
      </div>
      <div class="ops">
        <el-button :icon="Plus" @click="addRow">添加一条</el-button>
        <el-button :icon="Refresh" :disabled="saving" @click="load">重新加载</el-button>
        <el-button type="primary" :loading="saving" :disabled="!dirty" @click="save">保存</el-button>
      </div>
    </div>

    <el-alert type="info" :closable="false" show-icon class="tip"
      title="内容保存后小程序与管理端立即生效（小程序无需重新发版）；序号按当前顺序自动排列。" />

    <el-table v-loading="loading" :data="rows" border stripe empty-text="暂无内容，点「添加一条」">
      <el-table-column label="序号" width="80" align="center">
        <template #default="{ $index }">
          <span class="no">{{ $index + 1 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="内容">
        <template #default="{ row }">
          <el-input v-model="row.title" type="textarea" :autosize="{ minRows: 1, maxRows: 4 }"
            maxlength="255" show-word-limit placeholder="请输入该条内容" @input="dirty = true" />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="170" align="center">
        <template #default="{ $index }">
          <el-button link type="primary" :disabled="$index === 0" @click="move($index, -1)">上移</el-button>
          <el-button link type="primary" :disabled="$index === rows.length - 1"
            @click="move($index, 1)">下移</el-button>
          <el-button link type="danger" @click="removeRow($index)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="foot text-muted">
      只有管理员能保存；保安等角色可以查看但不能修改。修改后请顺手通知现场，避免与纸质张贴版本不一致。
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { getSafetyRulesAdmin, saveSafetyRules } from '@/api'

interface Row {
  title: string
}

const data = ref<{ title: string; updatedAt: string } | null>(null)
const rows = ref<Row[]>([])
const loading = ref(false)
const saving = ref(false)
const dirty = ref(false)

async function load() {
  if (dirty.value) {
    const ok = await ElMessageBox.confirm('有未保存的修改，确定放弃并重新加载？', '提示', {
      type: 'warning'
    }).catch(() => false)
    if (!ok) return
  }
  loading.value = true
  try {
    const result = await getSafetyRulesAdmin()
    data.value = { title: result.title, updatedAt: result.updatedAt }
    rows.value = (result.items || []).map((item) => ({ title: item.title }))
    dirty.value = false
  } finally {
    loading.value = false
  }
}

function addRow() {
  rows.value.push({ title: '' })
  dirty.value = true
}

function removeRow(index: number) {
  rows.value.splice(index, 1)
  dirty.value = true
}

function move(index: number, delta: number) {
  const target = index + delta
  if (target < 0 || target >= rows.value.length) return
  const list = rows.value
  const [item] = list.splice(index, 1)
  list.splice(target, 0, item)
  dirty.value = true
}

async function save() {
  const items = rows.value.map((r) => r.title.trim()).filter((t) => t !== '')
  if (items.length === 0) {
    ElMessage.warning('至少保留一条内容')
    return
  }
  saving.value = true
  try {
    const result = await saveSafetyRules(items)
    ElMessage.success(`已保存 ${result.count} 条`)
    dirty.value = false
    await load()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.title {
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.sub {
  margin-top: 6px;
  font-size: 12px;
}
.dirty {
  color: var(--el-color-warning);
}
.ops {
  display: flex;
  gap: 8px;
}
.tip {
  margin-bottom: 12px;
}
.no {
  display: inline-block;
  min-width: 22px;
  padding: 0 6px;
  border-radius: 11px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
  line-height: 22px;
}
.foot {
  margin-top: 12px;
  font-size: 12px;
}
</style>
