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
            @click="openMembers(row)"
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

    <!-- 点「共 N 人」弹出：这个部门的在职人员（只读速览，需要改动再去员工管理） -->
    <el-dialog v-model="membersVisible" :title="membersTitle" width="960px" top="7vh">
      <el-table
        v-loading="membersLoading"
        :data="members"
        border
        stripe
        max-height="56vh"
        empty-text="该部门暂无在职人员"
      >
        <el-table-column prop="name" label="姓名" width="110" fixed />
        <el-table-column prop="title" label="岗位" width="130" />
        <el-table-column prop="phone" label="手机号" width="140" />
        <el-table-column prop="idCard" label="身份证号" min-width="200" />
        <el-table-column prop="plateNo" label="车牌号" width="120" />
        <el-table-column prop="statusText" label="状态" width="90" />
        <el-table-column prop="remark" label="备注" min-width="140" />
      </el-table>
      <template #footer>
        <span class="members-foot">
          <span class="text-muted">共 {{ membersTotal }} 人{{ membersTotal > members.length ? `（仅显示前 ${members.length} 人）` : '' }}</span>
          <span>
            <el-button @click="membersVisible = false">关闭</el-button>
            <el-button type="primary" @click="gotoEmployees">去员工管理（可编辑/下发）</el-button>
          </span>
        </span>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { createDept, deleteDept, listDepts, listEmployees, updateDept } from '@/api'
import type { DeptView, EmployeeView } from '@/api/types'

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

/** 员工数可点：弹窗列出该部门在职人员（只读），需要改动再跳员工管理 */
const membersVisible = ref(false)
const membersLoading = ref(false)
const members = ref<EmployeeView[]>([])
const membersTotal = ref(0)
const membersDeptId = ref<number | null>(null)
const membersTitle = computed(
  () => `${depts.value.find((d) => d.id === membersDeptId.value)?.name ?? ''} · 在职人员`
)

async function openMembers(row: DeptView) {
  membersDeptId.value = row.id
  members.value = []
  membersTotal.value = row.employeeCount
  membersVisible.value = true
  membersLoading.value = true
  try {
    const result = await listEmployees({ deptId: row.id, page: 1, size: 100 })
    members.value = result.list
    membersTotal.value = result.total
  } finally {
    membersLoading.value = false
  }
}

function gotoEmployees() {
  const id = membersDeptId.value
  membersVisible.value = false
  if (id) {
    router.push({ path: '/employees', query: { deptId: String(id) } })
  }
}

onMounted(load)
</script>

<style scoped>
.count-zero {
  color: var(--el-text-color-secondary);
}

.members-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
</style>
