<template>
  <div class="page-card">
    <div class="toolbar">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增部门</el-button>
      <span class="spacer" />
      <span class="text-muted">这里的部门会出现在「员工管理」的新增/编辑下拉里，导入模板按部门分类名称匹配</span>
    </div>

    <el-table v-loading="loading" :data="depts" border stripe>
      <el-table-column prop="name" label="部门分类" min-width="220" sortable />
      <el-table-column label="员工数" width="120">
        <template #default="{ row }">
          <el-link
            type="primary"
            :underline="false"
            :class="{ 'count-zero': row.employeeCount === 0 }"
            :title="`查看「${row.name}」的在职人员`"
            @click="openEmployees(row)"
          >
            共 {{ row.employeeCount }} 人 ›
          </el-link>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑部门' : '新增部门'" width="520px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="部门分类" required>
          <el-input v-model="form.name" maxlength="64" placeholder="如 物资管理" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { createDept, deleteDept, listDepts, updateDept } from '@/api'
import type { DeptView } from '@/api/types'

const router = useRouter()
const loading = ref(false)
const saving = ref(false)
const depts = ref<DeptView[]>([])

const dialogVisible = ref(false)
const editing = ref(false)
const editingId = ref<number | null>(null)
const form = ref({ name: '' })

async function load() {
  loading.value = true
  try {
    depts.value = await listDepts()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = false
  editingId.value = null
  form.value = { name: '' }
  dialogVisible.value = true
}

function openEdit(row: DeptView) {
  editing.value = true
  editingId.value = row.id
  form.value = { name: row.name }
  dialogVisible.value = true
}

async function submit() {
  if (!form.value.name.trim()) {
    ElMessage.warning('请填写部门分类')
    return
  }
  saving.value = true
  try {
    const payload = { deptName: form.value.name.trim() }
    if (editing.value && editingId.value) {
      await updateDept(editingId.value, payload)
      ElMessage.success('已保存')
    } else {
      await createDept(payload)
      ElMessage.success('部门已新增，员工管理里可以直接选了')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function remove(row: DeptView) {
  await ElMessageBox.confirm(`确认删除部门「${row.name}」？`, '删除部门', { type: 'warning' })
  await deleteDept(row.id)
  ElMessage.success('已删除')
  await load()
}

/** 员工数可点：带着部门条件打开员工管理（在职名单），在那边直接看人/下发/编辑 */
function openEmployees(row: DeptView) {
  router.push({ path: '/employees', query: { deptId: String(row.id) } })
}

onMounted(load)
</script>

<style scoped>
.count-zero {
  color: var(--el-text-color-secondary);
}
</style>
