<template>
  <div class="page-card">
    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <el-tab-pane label="在职名单" name="active" />
      <el-tab-pane label="删除历史" name="deleted" />
    </el-tabs>

    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="姓名 / 手机号后四位" clearable
        style="width: 240px" @keyup.enter="search" />
      <el-select v-if="activeTab === 'active'" v-model="query.status" placeholder="状态" clearable
        style="width: 120px">
        <el-option label="在职" :value="1" />
        <el-option label="待复核" :value="2" />
        <el-option label="停用" :value="3" />
      </el-select>
      <el-select v-model="query.deptId" placeholder="部门" clearable filterable style="width: 180px">
        <el-option v-for="d in depts" :key="d.id" :label="d.name" :value="d.id" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <span class="spacer" />
      <template v-if="activeTab === 'active'">
        <el-button type="primary" :icon="Plus" @click="openCreate">新增员工</el-button>
        <el-button :icon="Refresh" @click="syncAll">同步名单</el-button>
        <el-button :icon="Download" :loading="exporting" @click="doExport">
          导出名单<template v-if="selected.length">（{{ selected.length }}）</template>
        </el-button>
        <el-button type="danger" plain :icon="Delete" :disabled="selected.length === 0"
          @click="batchDelete">批量删除<template v-if="selected.length">（{{ selected.length }}）</template></el-button>
        <el-upload :show-file-list="false" :auto-upload="false" accept=".xlsx,.xls" :on-change="onImportFile">
          <el-button :icon="Upload">Excel 导入</el-button>
        </el-upload>
      </template>
      <template v-else>
        <el-button :icon="Download" :loading="exporting" @click="doExport">
          导出名单<template v-if="selected.length">（{{ selected.length }}）</template>
        </el-button>
        <el-button type="success" plain :icon="RefreshLeft" :disabled="selected.length === 0"
          @click="openRestore">恢复在职<template v-if="selected.length">（{{ selected.length }}）</template></el-button>
        <el-button type="danger" :icon="Delete" :disabled="selected.length === 0"
          @click="batchPurge">彻底删除<template v-if="selected.length">（{{ selected.length }}）</template></el-button>
      </template>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" @selection-change="onSelectionChange">
      <el-table-column type="selection" width="46" fixed="left" reserve-selection />
      <el-table-column prop="name" label="姓名" width="110"  sortable />
      <el-table-column prop="deptName" label="部门" width="110"  sortable />
      <el-table-column prop="plateNo" label="车牌" width="110" sortable>
        <template #default="{ row }">{{ row.plateNo || '-' }}</template>
      </el-table-column>
      <el-table-column prop="title" label="岗位" width="110"  sortable />
      <el-table-column prop="phoneMask" label="手机号" width="130"  sortable />
      <el-table-column prop="idCardMask" label="身份证" width="180"  sortable />
      <el-table-column v-if="activeTab === 'deleted'" prop="deletedAt" label="删除时间" width="170" />
      <el-table-column v-if="activeTab === 'active'" label="有效期" width="200">
        <template #default="{ row }">
          <span class="text-muted">{{ row.validFrom || '-' }} ~ {{ row.validTo || '-' }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="activeTab === 'active'" label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : row.status === 2 ? 'warning' : 'info'" size="small">
            {{ row.statusText }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="照片" width="100">
        <template #default="{ row }">
          <el-tag :type="row.faceStatus >= 1 ? 'success' : 'info'" size="small">
            {{ row.faceStatusText }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="activeTab === 'active'" label="操作" width="310" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="primary" @click="openFace(row)">照片</el-button>
          <el-button link type="primary" @click="syncOne(row)">下发</el-button>
          <el-button v-if="row.status === 3" link type="success" @click="enable(row)">恢复在职</el-button>
          <el-button v-else link type="danger" @click="stop(row)">停用</el-button>
          <el-button link type="danger" @click="softRemove(row)">删除</el-button>
        </template>
      </el-table-column>
      <el-table-column v-if="activeTab === 'deleted'" label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="success" @click="openRestore([row])">恢复在职</el-button>
          <el-button link type="danger" @click="purge(row)">彻底删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination v-model:current-page="page" v-model:page-size="size" :total="total"
        :page-sizes="PAGE_SIZES" layout="total, sizes, prev, pager, next, jumper"
        @current-change="load" @size-change="onSizeChange" />
    </div>

    <el-dialog v-model="formVisible" :title="form.id ? '编辑员工' : '新增员工'" width="620px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="姓名" prop="name">
          <el-input v-model="form.name" />
        </el-form-item>
        <el-form-item label="部门">
          <el-select v-model="form.deptId" clearable placeholder="选择部门" style="width: 100%">
            <el-option v-for="d in depts" :key="d.id" :label="d.name" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="岗位">
          <el-select v-model="form.title" filterable allow-create default-first-option clearable
            placeholder="选择岗位（也可直接输入新岗位）" style="width: 100%"
            @visible-change="(open: boolean) => open && loadPosts()">
            <el-option v-for="p in posts" :key="p.id" :label="p.name" :value="p.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="车牌号">
          <el-input v-model="form.plateNo" maxlength="16" placeholder="如 京A12345" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" placeholder="11 位手机号，留空表示不修改" />
        </el-form-item>
        <el-form-item label="身份证号" prop="idCard">
          <el-input v-model="form.idCard" placeholder="18 位，留空表示不修改" />
        </el-form-item>
        <el-form-item label="有效期">
          <div class="date-range">
            <el-date-picker v-model="validFrom" type="date" value-format="YYYY-MM-DD"
              placeholder="开始日期（可不填）" style="width: 46%" />
            <span class="date-sep">至</span>
            <el-date-picker v-model="validTo" type="date" value-format="YYYY-MM-DD"
              placeholder="结束日期（可不填）" style="width: 46%" />
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="restoreVisible" title="恢复在职" width="480px">
      <el-alert type="info" :closable="false" show-icon
        title="部门与岗位可能已经变化，可以在这里重新选择；不选则沿用删除前的原值。"
        style="margin-bottom: 12px" />
      <el-form label-width="80px">
        <el-form-item label="部门">
          <el-select v-model="restoreForm.deptId" clearable filterable placeholder="沿用原部门"
            style="width: 100%">
            <el-option v-for="d in depts" :key="d.id" :label="d.name" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="岗位">
          <el-select v-model="restoreForm.title" filterable allow-create default-first-option clearable
            placeholder="沿用原岗位" style="width: 100%"
            @visible-change="(open: boolean) => open && loadPosts()">
            <el-option v-for="p in posts" :key="p.id" :label="p.name" :value="p.name" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="restoreVisible = false">取消</el-button>
        <el-button type="primary" :loading="restoring" @click="doRestore">
          恢复 {{ restoreTargets.length }} 人
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="faceVisible" title="员工人脸照片" width="640px">
      <el-alert type="info" :closable="false" show-icon
        title="≤2MB 直接上传；超过 2MB 自动压缩。分辨率不低于 400×400，单人正面。上传即生效并进入待下发"
        style="margin-bottom: 12px" />
      <div class="face-drop" :class="{ 'is-over': dragOver }"
        @dragover.prevent="dragOver = true" @dragleave.prevent="dragOver = false" @drop.prevent="onFaceDrop">
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">将照片拖到此处，或<em>点击选择</em></div>
        <input id="face-file-input" ref="faceInput" class="face-file-input" type="file"
          accept="image/jpeg,image/png" title="点击选择照片" @change="onFacePicked" />
      </div>

      <el-table :data="faces" border stripe style="margin-top: 16px" size="small">
        <el-table-column label="照片" width="90">
          <template #default="{ row }">
            <el-image v-if="row.url" :src="row.url" :preview-src-list="[row.url]" fit="cover"
              preview-teleported class="face-thumb" />
            <span v-else class="text-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="160">
          <template #default="{ row }">{{ row.createdAt || '-' }}</template>
        </el-table-column>
        <el-table-column label="尺寸" width="110">
          <template #default="{ row }">{{ row.width }}×{{ row.height }}</template>
        </el-table-column>
        <el-table-column label="大小" width="90">
          <template #default="{ row }">{{ Math.round((row.sizeBytes || 0) / 1024) }} KB</template>
        </el-table-column>
        <el-table-column label="当前" width="80">
          <template #default="{ row }">
            <el-tag v-if="row.current" type="success" size="small">生效</el-tag>
            <span v-else class="text-muted">历史</span>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules, type UploadFile } from 'element-plus'
import { Delete, Download, Plus, Refresh, RefreshLeft, Upload, UploadFilled } from '@element-plus/icons-vue'
import {
  batchDeleteEmployees,
  batchPurgeEmployees,
  batchRestoreEmployees,
  createEmployee,
  enableEmployee,
  exportEmployees,
  importEmployees,
  listDepts,
  listEmployeeFaces,
  listEmployees,
  listVisitDict,
  purgeEmployee,
  stopEmployee,
  syncAllEmployees,
  syncEmployee,
  updateEmployee,
  uploadEmployeeFace
} from '@/api'
import type { DeptView, EmployeeFace, EmployeeView, VisitDict } from '@/api/types'

const rows = ref<EmployeeView[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(Number(localStorage.getItem('ui.employee-page-size')) || 20)
const loading = ref(false)
const selected = ref<EmployeeView[]>([])
const deleting = ref(false)
/** 在职名单 / 删除历史 */
const activeTab = ref<'active' | 'deleted'>('active')
/** 每页显示数量（记住上次选择） */
const PAGE_SIZES = [10, 20, 50, 100]
const SIZE_KEY = 'ui.employee-page-size'

function onTabChange() {
  selected.value = []
  page.value = 1
  load()
}

function onSizeChange() {
  localStorage.setItem(SIZE_KEY, String(size.value))
  page.value = 1
  load()
}
const exporting = ref(false)
const query = reactive<{ keyword: string; status: number | undefined; deptId: number | undefined }>({
  keyword: '',
  status: undefined,
  deptId: undefined
})

const depts = ref<DeptView[]>([])
/** 岗位字典（基础字典 POST，C-74） */
const posts = ref<VisitDict[]>([])

/** 岗位下拉：打开时刷新，管理端刚新增的岗位立刻可选 */
async function loadPosts() {
  try {
    posts.value = await listVisitDict('POST')
  } catch {
    posts.value = []
  }
}
const formVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const validFrom = ref<string | null>(null)
const validTo = ref<string | null>(null)
const form = reactive<Record<string, any>>({
  id: null,
  name: '',
  deptId: null,
  title: '',
  plateNo: '',
  phone: '',
  idCard: '',
  remark: ''
})

const rules: FormRules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }]
}

const faceVisible = ref(false)
const faces = ref<EmployeeFace[]>([])
const faceEmployee = ref<EmployeeView | null>(null)

async function load() {
  loading.value = true
  try {
    const result = await listEmployees({
      keyword: query.keyword || undefined,
      status: activeTab.value === 'active' ? query.status : undefined,
      deptId: query.deptId,
      page: page.value,
      size: size.value,
      view: activeTab.value === 'deleted' ? 'deleted' : undefined
    })
    rows.value = result.list
    total.value = result.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function openCreate() {
  Object.assign(form, { id: null, name: '', deptId: null, title: '', plateNo: '', phone: '', idCard: '', remark: '' })
  validFrom.value = null
  validTo.value = null
  formVisible.value = true
}

function openEdit(row: EmployeeView) {
  Object.assign(form, {
    id: row.id,
    name: row.name,
    deptId: row.deptId,
    title: row.title,
    plateNo: row.plateNo,
    phone: '',
    idCard: '',
    remark: row.remark
  })
  validFrom.value = row.validFrom || null
  validTo.value = row.validTo || null
  formVisible.value = true
}

async function save() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  const payload: Record<string, unknown> = {
    name: form.name,
    deptId: form.deptId,
    title: form.title,
    phone: form.phone || undefined,
    idCard: form.idCard || undefined,
    validFrom: validFrom.value || null,
    validTo: validTo.value || null,
    remark: form.remark,
    plateNo: form.plateNo || undefined
  }
  saving.value = true
  try {
    if (form.id) {
      await updateEmployee(form.id, payload)
      ElMessage.success('已保存')
    } else {
      await createEmployee(payload)
      ElMessage.success('已创建')
    }
    formVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function stop(row: EmployeeView) {
  await ElMessageBox.confirm(
    `停用后「${row.name}」将不再能刷脸通行，并从设备名单移除。确认？`,
    '停用员工',
    { type: 'warning' }
  )
  await stopEmployee(row.id)
  ElMessage.success('已停用')
  await load()
}

/** 单条删除（与批量删除同口径：可恢复，进「删除历史」） */
async function softRemove(row: EmployeeView) {
  await ElMessageBox.confirm(
    `删除后「${row.name}」将不再能通行，并从设备名单移除；档案会进入「删除历史」，可以恢复。确认删除？`,
    '删除员工',
    { type: 'warning', confirmButtonText: '确认删除', confirmButtonClass: 'el-button--danger' }
  )
  try {
    await batchDeleteEmployees([row.id])
    ElMessage.success('已删除，可在「删除历史」里恢复')
    await load()
  } catch (error) {
    const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(message || '删除失败')
  }
}

/** 彻底删除（仅删除历史）：授权、设备名单、人脸照片、车牌一并清掉，不可恢复 */
async function purge(row: EmployeeView) {
  await ElMessageBox.confirm(
    `「${row.name}」的档案、人脸照片、车牌与门禁名单将一并清除，且**不可恢复**。确认彻底删除？`,
    '彻底删除员工',
    { type: 'error', confirmButtonText: '彻底删除', confirmButtonClass: 'el-button--danger' }
  )
  try {
    await purgeEmployee(row.id)
    ElMessage.success('已彻底删除')
    await load()
  } catch (error) {
    const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(message || '删除失败')
  }
}

/** 恢复在职：等于重新新增一遍，授权与设备名单会重新下发 */
async function enable(row: EmployeeView) {
  await ElMessageBox.confirm(
    `恢复后「${row.name}」会重新下发到设备，可再次刷脸通行。确认？`,
    '恢复在职',
    { type: 'info' }
  )
  try {
    await enableEmployee(row.id)
    ElMessage.success('已恢复在职，名单正在下发')
    await load()
  } catch (error) {
    const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(message || '恢复失败')
  }
}

/** 单个员工重新下发（入职/换照片已自动下发，这里是补偿） */
async function syncOne(row: EmployeeView) {
  const result = await syncEmployee(row.id)
  ElMessage.success(`已同步「${row.name}」：${result.devices} 台设备，成功 ${result.success}，失败 ${result.fail}`)
}

/** 一键全量：在岗全部下发 + 停用全部撤销 */
async function syncAll() {
  await ElMessageBox.confirm(
    '将把所有在岗员工下发到全部启用门点设备，并撤销停用员工的名单。设备较多时可能需要几十秒。',
    '同步员工名单',
    { type: 'warning' }
  )
  const result = await syncAllEmployees()
  ElMessageBox.alert(
    `${result.message}；授权 ${result.grants} 条，设备 ${result.devices} 台次，成功 ${result.success}，失败 ${result.fail}`,
    '同步结果',
    { type: result.fail > 0 ? 'warning' : 'success' }
  )
  await load()
}

async function doExport() {
  exporting.value = true
  try {
    // 勾了就只导出勾选的，没勾就导出全部
    const ids = selected.value.map((r) => r.id)
    const blob = await exportEmployees(ids.length ? ids : undefined)
    const url = URL.createObjectURL(blob as Blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `员工名单-${new Date().toISOString().slice(0, 10)}.xlsx`
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success(ids.length
      ? `已导出勾选的 ${ids.length} 人（含人脸照片，手机号与身份证号为明文）`
      : '已导出全部（含人脸照片，手机号与身份证号为明文）')
  } catch (error) {
    const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(message || '导出失败')
  } finally {
    exporting.value = false
  }
}

function onSelectionChange(list: EmployeeView[]) {
  selected.value = list
}

/** 勾选批量删除：撤授权、从设备删名单，档案保留进「删除历史」，可恢复 */
async function batchDelete() {
  const names = selected.value.map((r) => r.name).slice(0, 8).join('、')
  const more = selected.value.length > 8 ? ` 等 ${selected.value.length} 人` : ''
  await ElMessageBox.confirm(
    `将删除 ${selected.value.length} 名员工（${names}${more}）：会撤销门禁授权并从设备名单移除，` +
      `档案进入「删除历史」，可以恢复。确认删除？`,
    '批量删除员工',
    { type: 'warning', confirmButtonText: '确认删除', confirmButtonClass: 'el-button--danger' }
  )
  deleting.value = true
  try {
    const result = await batchDeleteEmployees(selected.value.map((r) => r.id))
    handleBatchResult(result, '已删除')
    selected.value = []
    await load()
  } finally {
    deleting.value = false
  }
}

/** 删除历史里勾选「彻底删除」：真删，不可恢复 */
async function batchPurge() {
  const names = selected.value.map((r) => r.name).slice(0, 8).join('、')
  const more = selected.value.length > 8 ? ` 等 ${selected.value.length} 人` : ''
  await ElMessageBox.confirm(
    `将彻底删除 ${selected.value.length} 名员工（${names}${more}）：档案、人脸照片、车牌与门禁名单一并清除，` +
      `**不可恢复**。确认彻底删除？`,
    '彻底删除',
    { type: 'error', confirmButtonText: '彻底删除', confirmButtonClass: 'el-button--danger' }
  )
  deleting.value = true
  try {
    const result = await batchPurgeEmployees(selected.value.map((r) => r.id))
    handleBatchResult(result, '已彻底删除')
    selected.value = []
    await load()
  } finally {
    deleting.value = false
  }
}

function handleBatchResult(result: { deleted: number; failed: number; errors: string[] }, verb: string) {
  if (result.failed > 0) {
    ElMessageBox.alert(
      `${verb} ${result.deleted} 人，失败 ${result.failed} 人：\n${(result.errors || []).join('\n')}`,
      '批量操作结果',
      { type: 'warning' }
    )
  } else {
    ElMessage.success(`${verb} ${result.deleted} 人`)
  }
}

/* ---------------- 恢复在职（可重新选择部门/岗位） ---------------- */

const restoreVisible = ref(false)
const restoring = ref(false)
const restoreTargets = ref<EmployeeView[]>([])
const restoreForm = reactive<{ deptId: number | undefined; title: string }>({
  deptId: undefined,
  title: ''
})

function openRestore(rowsArg?: EmployeeView[]) {
  restoreTargets.value = rowsArg && rowsArg.length ? rowsArg : selected.value
  if (restoreTargets.value.length === 0) {
    ElMessage.warning('请先勾选要恢复的员工')
    return
  }
  // 单条恢复时用该员工原来的部门/岗位做默认值，批量时不预填避免误改
  const only = restoreTargets.value.length === 1 ? restoreTargets.value[0] : null
  restoreForm.deptId = only?.deptId ?? undefined
  restoreForm.title = only?.title || ''
  restoreVisible.value = true
}

async function doRestore() {
  restoring.value = true
  try {
    const result = await batchRestoreEmployees(
      restoreTargets.value.map((r) => r.id),
      restoreForm.deptId ?? null,
      restoreForm.title || null
    )
    handleBatchResult(result, '已恢复在职')
    restoreVisible.value = false
    selected.value = []
    await load()
  } finally {
    restoring.value = false
  }
}

function onImportFile(file: UploadFile) {
  if (!file.raw) return
  ElMessageBox.confirm(`导入 ${file.name}？`, '批量导入', { type: 'info' }).then(async () => {
    const result = await importEmployees(file.raw as File)
    const errorText = result.errors.length
      ? '\n\n错误：\n' + result.errors.map((e) => `第 ${e.row} 行：${e.message}`).join('\n')
      : ''
    ElMessageBox.alert(`共 ${result.total} 行，成功 ${result.success} 行${errorText}`, '导入结果', {
      type: result.errors.length ? 'warning' : 'success'
    })
    await load()
  })
}

async function openFace(row: EmployeeView) {
  faceEmployee.value = row
  // 只显示当前生效的照片，历史版本不再展示（2026-12-02）
  faces.value = (await listEmployeeFaces(row.id)).filter((f) => f.current)
  faceVisible.value = true
}

const faceInput = ref<HTMLInputElement | null>(null)
const dragOver = ref(false)

function onFacePicked(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = '' // 允许连续选同一个文件
  if (file) void uploadFaceFile(file)
}

function onFaceDrop(event: DragEvent) {
  dragOver.value = false
  const file = event.dataTransfer?.files?.[0]
  if (file) void uploadFaceFile(file)
}

async function uploadFaceFile(file: File) {
  if (!faceEmployee.value) return
  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择图片文件（JPG / PNG）')
    return
  }
  try {
    await uploadEmployeeFace(faceEmployee.value.id, file)
    ElMessage.success('照片已上传，等待下发')
    faces.value = (await listEmployeeFaces(faceEmployee.value.id)).filter((f) => f.current)
    await load()
  } catch (error) {
    const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(message || '照片上传失败')
  }
}

onMounted(async () => {
  depts.value = await listDepts()
  await Promise.all([loadPosts(), load()])
})
</script>

<style scoped>
.date-range {
  display: flex;
  align-items: center;
  width: 100%;
}

.date-sep {
  width: 8%;
  text-align: center;
  color: #909399;
}

.face-drop {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 28px 16px;
  border: 1px dashed #c0c4cc;
  border-radius: 6px;
  background: #fafafa;
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s;
  user-select: none;
}

.face-drop:hover,
.face-drop.is-over {
  border-color: #409eff;
  background: #ecf5ff;
}

.face-drop .el-icon--upload {
  font-size: 48px;
  color: #a8abb2;
  margin-bottom: 8px;
}

.face-drop .el-upload__text {
  font-size: 14px;
  color: #606266;
}

.face-drop .el-upload__text em {
  color: #409eff;
  font-style: normal;
}

/* 透明的原生 file input 直接铺满整个拖拽区：点击命中的就是 input 本身，
   100% 触发浏览器文件选择框，不依赖 label 关联或脚本 click() */
.face-file-input {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  opacity: 0;
  cursor: pointer;
}

.face-thumb {
  width: 56px;
  height: 56px;
  border-radius: 4px;
  display: block;
}
</style>
