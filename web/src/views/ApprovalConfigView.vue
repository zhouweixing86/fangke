<template>
  <div class="page-card">
    <el-tabs v-model="tab">
      <el-tab-pane label="审批流程" name="flow">
        <div class="toolbar">
          <el-select :model-value="form.id ?? undefined" placeholder="切换模板" clearable
            style="width: 220px" @change="pickTemplate">
            <el-option v-for="t in templates" :key="t.id" :value="t.id"
              :label="`${t.templateName}（${t.deptName || '全单位'}）`" />
          </el-select>
          <el-button @click="newTemplate">新建模板</el-button>
          <el-input v-model="form.templateName" placeholder="模板名称" style="width: 220px" maxlength="64" />
          <el-select v-model="form.deptId" placeholder="适用部门（全单位）" clearable style="width: 200px">
            <el-option v-for="d in depts" :key="d.id" :label="d.name" :value="d.id" />
          </el-select>
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
          <span class="spacer" />
          <el-tag type="info" size="small">节点按顺序串行执行，最后一个节点通过才下发门禁授权</el-tag>
        </div>
        <el-alert v-if="!form.enabled" type="warning" :closable="false" show-icon style="margin-bottom: 10px"
          title="模板已停用：新提交的预约免审批、自动通过（不再生成审批待办，提交即发放门点权限）" />
        <el-alert type="info" :closable="false" show-icon style="margin-bottom: 10px"
          title="保存后只影响「之后新提交的预约」：已在途的审批按提交时的科室/人员走完（提交时已快照流程），不会被新模板改变。" />

        <div v-for="(node, i) in form.nodes" :key="i" class="node-card">
          <div class="node-head">
            <span class="seq">{{ i + 1 }}</span>
            <el-input v-model="node.nodeName" placeholder="节点名称，如 部门领导审核" maxlength="64"
              style="width: 200px" />
            <el-radio-group v-model="node.assigneeType" size="small">
              <el-radio-button :value="4">部门领导</el-radio-button>
              <el-radio-button :value="1">指定人员</el-radio-button>
            </el-radio-group>
            <el-select v-if="node.assigneeType === 1" v-model="node.userIds" multiple clearable filterable
              placeholder="选择审批人（可多选，任一人通过即办结）" style="width: 260px">
              <el-option v-for="u in users" :key="u.id" :value="u.id"
                :label="u.realName || u.username" />
            </el-select>
            <el-tag v-else type="info" size="small" title="由该部门二维码的绑定人处理">
              该部门二维码绑定人可批
            </el-tag>
            <el-tag type="info" size="small" title="一个节点只建一条待办，该角色任意一人处理即办结">
              或签（任一人通过）
            </el-tag>
            <span class="spacer" />
            <el-button link type="primary" :disabled="i === 0" @click="move(i, -1)">上移</el-button>
            <el-button link type="primary" :disabled="i === form.nodes.length - 1"
              @click="move(i, 1)">下移</el-button>
            <el-button link type="danger" :disabled="form.nodes.length <= 1"
              @click="removeNode(i)">删除</el-button>
          </div>
          <div class="node-opts">
            <el-checkbox v-model="node.allowEditGates">允许调整开放门点</el-checkbox>
          </div>
          <div class="node-cc">
            <span class="label">办结后抄送</span>
            <el-select v-model="node.ccDeptIds" multiple clearable filterable placeholder="选择抄送部门（可不选）"
              style="width: 360px">
              <el-option v-for="d in depts" :key="d.id" :label="d.name" :value="d.id" />
            </el-select>
          </div>
        </div>

        <div class="toolbar" style="margin-top: 8px">
          <el-button :icon="Plus" @click="addNode">添加节点</el-button>
          <span class="spacer" />
          <el-button type="primary" :loading="saving" @click="saveFlow">保存审批流程</el-button>
          <el-button @click="loadFlow">重置</el-button>
        </div>

        <div class="submit-cc">
          <span class="label">提交时抄送</span>
          <el-select v-model="form.submitCcDeptIds" multiple clearable filterable placeholder="访客提交预约时通知这些部门"
            style="width: 420px">
            <el-option v-for="r in roles" :key="r.roleCode" :value="r.roleCode"
              :label="`${r.roleName}（${r.roleCode}）`" />
          </el-select>
        </div>

        <el-alert type="info" :closable="false" show-icon style="margin-top: 12px; max-width: 900px"
          title="抄送只通知、不阻断流程；站内通知会出现在管理端右上角的消息铃铛里。" />
      </el-tab-pane>

      <el-tab-pane label="催办设置" name="reminder">
        <el-form :model="reminder" label-width="150px" style="max-width: 620px">
          <el-form-item label="催办间隔（分钟）">
            <el-input-number v-model="reminder.reminderIntervalMin" :min="5" :max="1440" :step="5" />
          </el-form-item>
          <el-form-item label="单任务催办上限">
            <el-input-number v-model="reminder.reminderMaxPerTask" :min="1" :max="20" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="saving" @click="saveReminder">保存催办设置</el-button>
            <el-button @click="loadReminder">重置</el-button>
          </el-form-item>
        </el-form>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import {
  approvalRoles,
  createApprovalTemplate,
  getApprovalConfig,
  listApprovalTemplates,
  listAdminUsers,
  listDepts,
  updateApprovalConfig,
  updateApprovalTemplate
} from '@/api'
import type { ApprovalNodeView, RoleOption } from '@/api/types'

const tab = ref('flow')
const saving = ref(false)
const roles = ref<RoleOption[]>([])
const users = ref<{ id: number; realName: string; username: string }[]>([])
const depts = ref<import('@/api/types').DeptView[]>([])

/** 指定人员节点用：后台账号列表（最多 200，够用） */
async function loadUsers() {
  const page = await listAdminUsers({ page: 1, size: 200 })
  users.value = (page.list || []).map((u) => ({ id: u.id, realName: u.realName, username: u.username }))
}

interface NodeForm {
  nodeName: string
  /** 2=按角色（默认） 1=指定人员 */
  assigneeType: number
  assigneeRole: string
  userIds: number[]
  approveMode: string
  allowEditGates: boolean
  /** 办结后抄送部门（对应后端 approval_cc 的 DEPT:<id>） */
  ccDeptIds: number[]
}

const form = reactive<{
  id: number | null
  templateName: string
  enabled: boolean
  remark: string
  nodes: NodeForm[]
  submitCcDeptIds: number[]
  deptId: number | undefined
}>({
  id: null,
  templateName: '默认审批流程',
  enabled: true,
  remark: '',
  nodes: [{ nodeName: '部门领导审核', assigneeType: 1, assigneeRole: 'GUARD', userIds: [],
    approveMode: 'ANY', allowEditGates: true, ccDeptIds: [] }],
  submitCcDeptIds: [],
  deptId: undefined
})

const reminder = reactive({ reminderIntervalMin: 30, reminderMaxPerTask: 3 })

function toFormNode(node: ApprovalNodeView): NodeForm {
  return {
    nodeName: node.nodeName,
    assigneeType: node.assigneeType ?? 2,
    assigneeRole: node.assigneeRole || 'GUARD',
    userIds: node.userIds || [],
    approveMode: node.approveMode || 'SINGLE',
    allowEditGates: node.allowEditGates !== false,
    ccDeptIds: (node.ccRoles || []).filter((c) => c.startsWith("DEPT:")).map((c) => Number(c.slice(5)))
  }
}

async function loadRoles() {
  roles.value = await approvalRoles()
}

const templates = ref<import('@/api/types').ApprovalTemplateView[]>([])

/** 拉全部模板：一个部门可以有一套，全单位再留一套兜底（整改第 2 项）。 */
async function loadFlow() {
  templates.value = await listApprovalTemplates()
  const current = templates.value.find((t) => t.id === form.id) ?? templates.value[0]
  if (!current) {
    newTemplate()
    return
  }
  applyTemplate(current)
}

function emptyNodes(): NodeForm[] {
  return [{ nodeName: '部门领导审核', assigneeType: 1, assigneeRole: 'GUARD', userIds: [],
    approveMode: 'ANY', allowEditGates: true, ccDeptIds: [] }]
}

/** 新建：清空表单但不入库，保存时再创建 */
function newTemplate() {
  form.id = null
  form.templateName = '默认审批流程'
  form.enabled = true
  form.remark = ''
  form.deptId = undefined
  form.nodes = emptyNodes()
  form.submitCcDeptIds = []
}

function applyTemplate(template: import('@/api/types').ApprovalTemplateView) {
  form.id = template.id
  form.templateName = template.templateName
  form.enabled = template.enabled
  form.remark = template.remark
  form.deptId = template.deptId ?? undefined
  form.nodes = template.nodes.map(toFormNode)
  form.submitCcDeptIds = (template.submitCcRoles || []).filter((c) => c.startsWith("DEPT:")).map((c) => Number(c.slice(5)))
  if (form.nodes.length === 0) {
    form.nodes = emptyNodes()
  }
}

function pickTemplate(id: number) {
  const template = templates.value.find((t) => t.id === id)
  if (template) applyTemplate(template)
}

async function loadReminder() {
  const config = await getApprovalConfig()
  reminder.reminderIntervalMin = config.reminderIntervalMin
  reminder.reminderMaxPerTask = config.reminderMaxPerTask
}

function addNode() {
  form.nodes.push({
    nodeName: `审批科室 ${form.nodes.length + 1}`,
    assigneeType: 1,
    assigneeRole: 'GUARD',
    userIds: [],
    approveMode: 'ANY',
    allowEditGates: true,
    ccDeptIds: []
  })
}

function removeNode(index: number) {
  form.nodes.splice(index, 1)
}

function move(index: number, delta: number) {
  const target = index + delta
  if (target < 0 || target >= form.nodes.length) return
  const [node] = form.nodes.splice(index, 1)
  form.nodes.splice(target, 0, node)
}

async function saveFlow() {
  if (form.nodes.length === 0) {
    ElMessage.warning('至少要有一个审批科室')
    return
  }
  if (form.nodes.some((n) => !n.nodeName.trim())) {
    ElMessage.warning('节点名称不能为空')
    return
  }
  if (form.nodes.some((n) => n.assigneeType === 1 && (!n.userIds || n.userIds.length === 0))) {
    ElMessage.warning('指定人员的节点至少选一个审批人')
    return
  }
  if (form.nodes.some((n) => n.assigneeType !== 1 && !n.assigneeRole)) {
    ElMessage.warning('每个节点都要选择处理角色')
    return
  }
  const payload = {
    templateName: form.templateName || '默认审批流程',
    enabled: form.enabled,
    remark: form.remark,
    submitCcRoles: form.submitCcDeptIds.map((id) => `DEPT:${id}`),
    deptId: form.deptId ?? null,
    nodes: form.nodes.map((n) => ({
      nodeName: n.nodeName.trim(),
      assigneeType: n.assigneeType,
      assigneeRole: n.assigneeType === 1 ? null : n.assigneeRole,
      userIds: n.assigneeType === 1 ? n.userIds : [],
      approveMode: n.approveMode,
      allowEditGates: n.allowEditGates,
      ccRoles: n.ccDeptIds.map((id) => `DEPT:${id}`)
    }))
  }
  saving.value = true
  try {
    if (form.id) {
      await updateApprovalTemplate(form.id, payload)
    } else {
      // 新建后记住新 id，刷新列表时仍停留在刚建的这套上
      const created = await createApprovalTemplate(payload)
      form.id = created?.id ?? null
    }
    ElMessage.success('审批流程已保存')
    await loadFlow()
  } finally {
    saving.value = false
  }
}

async function saveReminder() {
  saving.value = true
  try {
    await updateApprovalConfig({
      approvalLevel: 1,
      l2Role: 'GUARD',
      reminderIntervalMin: reminder.reminderIntervalMin,
      reminderMaxPerTask: reminder.reminderMaxPerTask
    })
    ElMessage.success('催办设置已保存')
    await loadReminder()
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  depts.value = await listDepts()
  await Promise.all([loadRoles(), loadUsers()])
  await Promise.all([loadFlow(), loadReminder()])
})
</script>

<style scoped>
.node-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px 14px;
  margin-bottom: 10px;
  max-width: 980px;
  background: var(--el-fill-color-blank);
}

.node-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.seq {
  width: 22px;
  height: 22px;
  line-height: 22px;
  text-align: center;
  border-radius: 50%;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
}

.node-opts {
  margin-top: 8px;
  display: flex;
  gap: 18px;
}

.node-cc {
  margin-top: 6px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.submit-cc {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
