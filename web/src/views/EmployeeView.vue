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
      <el-table-column label="车牌" width="150" sortable :sort-by="plateSortBy">
        <template #default="{ row }">
          <el-tooltip v-if="(row.plates?.length || 0) > 1" placement="top"
            :content="row.plates.join('、')">
            <span>{{ row.plates[0] }} 等 {{ row.plates.length }} 辆</span>
          </el-tooltip>
          <span v-else>{{ row.plateNo || '-' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="岗位" width="110"  sortable />
      <el-table-column prop="phone" label="手机号" width="130"  sortable />
      <el-table-column prop="idCard" label="身份证" width="190"  sortable />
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
      <el-table-column v-if="activeTab === 'active'" label="操作" width="260" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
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

    <el-dialog v-model="formVisible" :title="form.id ? '编辑员工' : '新增员工'" width="640px"
      @closed="resetFaceState">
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
          <div class="plate-box">
            <div v-for="(item, idx) in form.plates" :key="idx" class="plate-row">
              <el-input v-model="form.plates[idx]" maxlength="16" placeholder="如 京A12345" />
              <el-button v-if="idx === form.plates.length - 1" :icon="Plus" circle plain type="primary"
                title="再添加一辆车" @click="addPlate" />
              <el-button v-if="form.plates.length > 1" :icon="Delete" circle plain type="danger"
                title="删除这辆车" @click="removePlate(idx)" />
            </div>
            <div class="text-muted plate-tip">
              一个员工可以登记多辆车：点 + 再加一行。每辆车都会下发到车闸，识别到任意一辆都记在本员工名下。
            </div>
          </div>
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" maxlength="11" placeholder="11 位手机号" />
        </el-form-item>
        <el-form-item label="身份证号" prop="idCard">
          <el-input v-model="form.idCard" maxlength="18" placeholder="18 位身份证号" />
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
        <el-form-item label="人脸照片">
          <div class="face-field" :class="{ 'is-over': dragOver }"
            @dragover.prevent="dragOver = true" @dragleave.prevent="dragOver = false" @drop.prevent="onFaceDrop">
            <div class="face-slot">
              <el-image v-if="currentFaceUrl" :src="currentFaceUrl" :preview-src-list="[currentFaceUrl]"
                preview-teleported fit="cover" class="face-pic" />
              <div v-else class="face-pic face-pic--empty">
                <el-icon><Picture /></el-icon>
              </div>
              <span class="face-cap">{{ currentFaceUrl ? '当前生效' : '未上传' }}</span>
            </div>
            <div v-if="pendingPreview" class="face-slot">
              <el-image :src="pendingPreview" :preview-src-list="[pendingPreview]"
                preview-teleported fit="cover" class="face-pic is-new" />
              <span class="face-cap is-new">保存后生效</span>
            </div>
            <div class="face-ops">
              <div class="face-hint">点击或拖入照片，JPG / PNG，≥400×400，超过 2MB 自动压缩</div>
              <div class="face-btns">
                <el-button size="small" :icon="Upload" @click="pickFace">选择照片</el-button>
                <el-button v-if="pendingFace" size="small" plain @click="clearPendingFace">撤销</el-button>
              </div>
            </div>
            <input ref="faceInput" class="face-file-input" type="file"
              accept="image/jpeg,image/png" @change="onFacePicked" />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="restoreVisible" title="恢复在职" width="480px">
      <el-alert v-if="restoreNeedsDept" type="warning" :closable="false" show-icon
        title="原部门已被删除，必须重新选择部门后才能恢复。"
        style="margin-bottom: 12px" />
      <el-alert v-else type="info" :closable="false" show-icon
        title="部门与岗位可能已经变化，可以在这里重新选择；不选则沿用删除前的原值。"
        style="margin-bottom: 12px" />
      <el-form label-width="80px">
        <el-form-item label="部门" :required="restoreNeedsDept">
          <el-select v-model="restoreForm.deptId" clearable filterable style="width: 100%"
            :placeholder="restoreNeedsDept ? '原部门已不存在，请选择新的部门' : '沿用原部门'">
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
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules, type UploadFile } from 'element-plus'
import { Delete, Download, Picture, Plus, Refresh, RefreshLeft, Upload } from '@element-plus/icons-vue'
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
import type { DeptView, EmployeeView, VisitDict } from '@/api/types'

const rows = ref<EmployeeView[]>([])
const route = useRoute()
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
  /** 一人多车：至少留一行，第一行是主车牌 */
  plates: [''],
  phone: '',
  idCard: '',
  remark: ''
})

/** 车牌列排序值：多车时按「车牌1、车牌2」拼串排，与展示一致 */
function plateSortBy(row: EmployeeView): string {
  return row.plates?.length ? row.plates.join('、') : (row.plateNo || '')
}

/** 车牌行：+ 加一辆、− 删一辆（最后一行永远保留） */
function addPlate() {
  form.plates.push('')
}

function removePlate(index: number) {
  form.plates.splice(index, 1)
  if (!form.plates.length) form.plates.push('')
}

/** 表单 → 接口：去空、去重（后端还会二次归一化与查重） */
function platesPayload(): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const item of form.plates as string[]) {
    const plate = (item || '').replace(/\s/g, '').toUpperCase()
    if (plate && !seen.has(plate)) {
      seen.add(plate)
      result.push(plate)
    }
  }
  return result
}

const rules: FormRules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }]
}

/**
 * 人脸照片：在新增/编辑弹窗内直接选择，点「保存」时随员工一并提交。
 * 2026-12-07 起取消独立的「照片」弹窗——列表里不再有照片入口。
 */
const pendingFace = ref<File | null>(null)
/** 待上传照片的本地预览（objectURL，切换/关闭时释放） */
const pendingPreview = ref('')
/** 编辑态：当前生效照片的预签名地址 */
const currentFaceUrl = ref('')
const faceInput = ref<HTMLInputElement | null>(null)
const dragOver = ref(false)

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
  Object.assign(form, { id: null, name: '', deptId: null, title: '', plateNo: '', plates: [''], phone: '', idCard: '', remark: '' })
  validFrom.value = null
  validTo.value = null
  resetFaceState()
  formVisible.value = true
}

async function openEdit(row: EmployeeView) {
  Object.assign(form, {
    id: row.id,
    name: row.name,
    deptId: row.deptId,
    title: row.title,
    plateNo: row.plateNo,
    plates: row.plates?.length ? [...row.plates] : (row.plateNo ? [row.plateNo] : ['']),
    // 2026-12-07：直接回填明文，不再「留空表示不修改」
    phone: row.phone || '',
    idCard: row.idCard || '',
    remark: row.remark
  })
  validFrom.value = row.validFrom || null
  validTo.value = row.validTo || null
  resetFaceState()
  formVisible.value = true
  // 照片放在弹窗底部：编辑时把当前生效照片带出来，可直接更换
  currentFaceUrl.value = await currentFaceOf(row.id)
}

async function save() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  const isNew = !form.id
  const plates = platesPayload()
  const payload: Record<string, unknown> = {
    name: form.name,
    deptId: form.deptId,
    title: form.title,
    phone: form.phone || undefined,
    idCard: form.idCard || undefined,
    validFrom: validFrom.value || null,
    validTo: validTo.value || null,
    remark: form.remark,
    plateNo: plates[0] || undefined,
    plates
  }
  saving.value = true
  try {
    if (isNew) {
      const created = await createEmployee(payload)
      // 先记住 id：照片上传失败时用户可以原地重试，不会重复建档
      form.id = created.id
    } else {
      await updateEmployee(form.id, payload)
    }
    if (pendingFace.value) {
      try {
        await uploadEmployeeFace(form.id as number, pendingFace.value)
        clearPendingFace()
        ElMessage.success(isNew ? '已创建，照片已上传（待下发）' : '已保存，照片已更新（待下发）')
      } catch (error) {
        ElMessage.error(`${errorText(error) || '照片上传失败'}——员工已保存，可重新选择照片后再点保存`)
        await load()
        return
      }
    } else {
      ElMessage.success(isNew ? '已创建' : '已保存')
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
/** 目标员工里有人的原部门已被删除 → 必须重新指定部门 */
const restoreNeedsDept = ref(false)

function openRestore(rowsArg?: EmployeeView[]) {
  restoreTargets.value = rowsArg && rowsArg.length ? rowsArg : selected.value
  if (restoreTargets.value.length === 0) {
    ElMessage.warning('请先勾选要恢复的员工')
    return
  }
  const deptIds = new Set(depts.value.map((d) => d.id))
  // 原部门被删掉的，恢复时必须重新指定（后端同样会拦）
  const missing = restoreTargets.value.some((r) => r.deptId != null && !deptIds.has(r.deptId))
  restoreNeedsDept.value = missing
  // 单条恢复时用该员工原来的部门/岗位做默认值，批量时不预填避免误改；原部门已删则不预填
  const only = restoreTargets.value.length === 1 ? restoreTargets.value[0] : null
  restoreForm.deptId = missing ? undefined : only?.deptId ?? undefined
  restoreForm.title = only?.title || ''
  restoreVisible.value = true
}

async function doRestore() {
  if (restoreNeedsDept.value && !restoreForm.deptId) {
    ElMessage.warning('原部门已被删除，请先选择新的部门')
    return
  }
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

/** 后端业务错误文案（BusinessException 走 message 字段） */
function errorText(error: unknown): string {
  return (error as { response?: { data?: { message?: string } } })?.response?.data?.message || ''
}

/** 当前生效照片的预签名地址（没有则空串） */
async function currentFaceOf(id: number): Promise<string> {
  try {
    const list = await listEmployeeFaces(id)
    return list.find((f) => f.current)?.url || ''
  } catch {
    return ''
  }
}

function resetFaceState() {
  clearPendingFace()
  currentFaceUrl.value = ''
}

function clearPendingFace() {
  pendingFace.value = null
  if (pendingPreview.value) URL.revokeObjectURL(pendingPreview.value)
  pendingPreview.value = ''
  if (faceInput.value) faceInput.value.value = ''
}

function pickFace() {
  faceInput.value?.click()
}

function setPendingFace(file: File) {
  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择图片文件（JPG / PNG）')
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('照片不能超过 10MB')
    return
  }
  if (pendingPreview.value) URL.revokeObjectURL(pendingPreview.value)
  pendingFace.value = file
  pendingPreview.value = URL.createObjectURL(file)
}

function onFacePicked(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (file) setPendingFace(file)
}

function onFaceDrop(event: DragEvent) {
  dragOver.value = false
  const file = event.dataTransfer?.files?.[0]
  if (file) setPendingFace(file)
}

onMounted(async () => {
  // 部门管理点「共 N 人」会带 ?deptId=xx 进来，直接按该部门过滤
  const fromQuery = Number(route.query.deptId)
  if (Number.isFinite(fromQuery) && fromQuery > 0) {
    query.deptId = fromQuery
  }
  depts.value = await listDepts()
  await Promise.all([loadPosts(), load()])
})

// 页面已打开时再从部门管理点进来（只变 query，组件不重建），同样要跟着换部门
watch(
  () => route.query.deptId,
  (value) => {
    const deptId = Number(value)
    if (Number.isFinite(deptId) && deptId > 0 && deptId !== query.deptId) {
      query.deptId = deptId
      page.value = 1
      load()
    }
  }
)
</script>

<style scoped>
.plate-box {
  width: 100%;
}

.plate-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.plate-row .el-input {
  flex: 1;
}

.plate-tip {
  font-size: 12px;
  line-height: 1.5;
}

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

/* 弹窗底部的人脸照片区：左侧缩略图（当前/待上传），右侧说明与选择按钮 */
.face-field {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  width: 100%;
  padding: 10px 12px;
  border: 1px dashed #dcdfe6;
  border-radius: 6px;
  transition: border-color 0.2s, background 0.2s;
}

.face-field.is-over {
  border-color: #409eff;
  background: #ecf5ff;
}

.face-slot {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.face-pic {
  width: 84px;
  height: 104px;
  border-radius: 6px;
  border: 1px solid #ebeef5;
  background: #f5f7fa;
  display: block;
}

.face-pic--empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
  font-size: 28px;
}

.face-pic.is-new {
  border-color: #409eff;
}

.face-cap {
  font-size: 12px;
  color: #909399;
}

.face-cap.is-new {
  color: #409eff;
}

.face-ops {
  flex: 1;
  min-width: 0;
  padding-top: 4px;
}

.face-hint {
  font-size: 12px;
  color: #909399;
  line-height: 1.6;
  margin-bottom: 10px;
}

.face-btns {
  display: flex;
  gap: 8px;
}

/* 原生 file input 隐藏，由「选择照片」按钮触发 click() */
.face-file-input {
  display: none;
}
</style>
