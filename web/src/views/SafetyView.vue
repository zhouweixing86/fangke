<template>
  <div class="safety-page" :style="pageStyle">
    <input ref="bgInput" type="file" accept="image/*" class="hidden-file" @change="onBgPicked" />
    <div class="doc">
      <div class="doc-head">
        <div v-if="!editing" class="doc-title">{{ data?.title || DEFAULT_TITLE }}</div>
        <el-input v-else v-model="form.title" class="title-input" type="textarea"
          :autosize="{ minRows: 1, maxRows: 4 }" maxlength="120" show-word-limit
          placeholder="标题，可回车换行（留空恢复默认）" />
        <div class="doc-sub">更新日期 {{ data?.updatedAt || '-' }}　·　共 {{ rows.length }} 条</div>
      </div>

      <div class="toolbar no-print">
        <template v-if="!editing">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button type="primary" :icon="Edit" @click="startEdit">编辑内容</el-button>
          <el-button :icon="Upload" @click="pickBg">更换背景图</el-button>
          <el-button v-if="bgUrl" @click="resetBg">恢复默认背景</el-button>
          <span class="spacer" />
          <span class="hint">内容保存后小程序与管理端立即生效，小程序无需重新发版</span>
        </template>
        <template v-else>
          <el-button :icon="Plus" @click="addRow">添加一条</el-button>
          <el-button :disabled="saving" @click="cancelEdit">取消</el-button>
          <el-button type="primary" :loading="saving" @click="save">保存</el-button>
          <span class="spacer" />
          <span class="hint">编号可自定义，勾「不显示编号」则不显示；内容里回车即手动换行</span>
        </template>
      </div>

      <div v-if="loading" class="loading">加载中…</div>

      <!-- 阅读态：正式文档排版 -->
      <ol v-else-if="!editing" class="rules">
        <li v-for="(row, index) in rows" :key="index" class="rule" :class="{ 'no-number': !row.noLabel }">
          <span v-if="row.noLabel" class="rule-no">{{ row.noLabel }}</span>
          <span class="rule-text">{{ row.text }}</span>
        </li>
      </ol>

      <!-- 编辑态：逐条编辑 + 排序；编号可自定义，也可选「不显示编号」 -->
      <div v-else class="editor">
        <div v-for="(row, index) in rows" :key="index" class="edit-row">
          <div class="edit-no">
            <el-input v-model="row.noInput" class="no-input" maxlength="8" placeholder="自动"
              :disabled="row.noHidden" title="留空＝用自动序号" />
            <el-checkbox v-model="row.noHidden" class="no-check">不显示编号</el-checkbox>
          </div>
          <el-input v-model="row.text" type="textarea" :autosize="{ minRows: 2, maxRows: 8 }"
            maxlength="500" show-word-limit placeholder="请输入该条内容，回车可手动换行" />
          <div class="edit-ops">
            <el-button link type="primary" :disabled="index === 0" @click="move(index, -1)">上移</el-button>
            <el-button link type="primary" :disabled="index === rows.length - 1"
              @click="move(index, 1)">下移</el-button>
            <el-button link type="danger" @click="removeRow(index)">删除</el-button>
          </div>
        </div>
        <div v-if="!rows.length" class="empty">暂无内容，点「添加一条」</div>
      </div>

      <div v-if="!editing" class="doc-foot">
        {{ data?.footer || DEFAULT_FOOTER }}
      </div>
      <!-- 底部提示语就在这里改：之前只在标题下方放输入框，容易被忽略 -->
      <div v-else class="doc-foot">
        <div class="foot-label">底部提示语（留空恢复默认）</div>
        <el-input v-model="form.footer" class="title-input" type="textarea" :rows="2" maxlength="200"
          show-word-limit placeholder="进入厂区作业前请逐条确认，违反者按本单位安全管理规定处理。" />
      </div>
      <div class="doc-foot muted">
        本页内容与小程序「安全作业“十个必须”」同源，由管理端维护。
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Edit, Plus, Refresh, Upload } from '@element-plus/icons-vue'
import {
  getAssetInfo,
  getSafetyRulesAdmin,
  publicAssetUrl,
  resetAsset,
  saveSafetyRules,
  uploadAsset
} from '@/api'
import safetyBg from '@/assets/safety-bg.jpg'

/**
 * 安全作业「十个必须」（docs/03 C-116 / C-117 / C-123）。
 *
 * <p>排版按正式公文样式：标题居中、编号悬挂缩进、行距放宽；
 * 背景默认用内置图片，管理员可上传替换（存在对象存储，发版不丢）。
 */
interface Row {
  /** 自定义编号输入框内容（留空＝自动序号） */
  noInput: string
  /** 勾上就不显示编号 */
  noHidden: boolean
  /** 内容（支持换行） */
  text: string
  /** 展示用编号：空串＝不显示 */
  noLabel: string
}

/** 后端没配置标题时用的默认值（与 SafetyRules.TITLE 保持一致）。 */
const DEFAULT_TITLE = '二三五处安全作业“十个必须”'
/** 底部提示语的默认文案（与 SafetyRules.FOOTER 保持一致）。 */
const DEFAULT_FOOTER = '进入厂区作业前请逐条确认，违反者按本单位安全管理规定处理。'

const data = ref<{ title: string; footer: string; updatedAt: string } | null>(null)
const rows = ref<Row[]>([])
const form = reactive({ title: '', footer: '' })
const loading = ref(false)
const saving = ref(false)
const editing = ref(false)

/* ---------------- 背景图（可替换） ---------------- */
const bgUrl = ref('')
const bgInput = ref<HTMLInputElement>()

async function loadBg() {
  try {
    const info = await getAssetInfo('safety-bg')
    bgUrl.value = info.configured ? publicAssetUrl('safety-bg', info.version) : ''
  } catch {
    bgUrl.value = ''
  }
}

function pickBg() {
  bgInput.value?.click()
}

async function onBgPicked(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) {
    return
  }
  if (file.size > 4 * 1024 * 1024) {
    ElMessage.warning('图片不能超过 4MB')
    return
  }
  const base64 = await new Promise<string>((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.readAsDataURL(file)
  })
  const info = await uploadAsset('safety-bg', file.type || 'image/jpeg', base64)
  bgUrl.value = publicAssetUrl('safety-bg', info.version || String(Date.now()))
  ElMessage.success('背景已更换')
}

async function resetBg() {
  await resetAsset('safety-bg')
  bgUrl.value = ''
  ElMessage.success('已恢复默认背景')
}

const pageStyle = computed(() => ({
  // 优先用管理员上传的背景图，没有就用内置图；图上压一层淡暗色保证白字清晰
  backgroundImage: `linear-gradient(rgba(10, 16, 26, 0.42), rgba(10, 16, 24, 0.55)), url(${bgUrl.value || safetyBg})`,
  backgroundAttachment: 'fixed',
  backgroundSize: 'cover',
  backgroundPosition: 'center'
}))

async function load() {
  loading.value = true
  try {
    const result = await getSafetyRulesAdmin()
    data.value = { title: result.title, footer: result.footer, updatedAt: result.updatedAt }
    form.title = result.title
    form.footer = result.footer || ''
    rows.value = (result.items || []).map((item) => {
      const label = (item as { noLabel?: string }).noLabel ?? String(item.no)
      return {
        noInput: label === String(item.no) ? '' : label,
        noHidden: label === '',
        text: item.title,
        noLabel: label
      }
    })
  } finally {
    loading.value = false
  }
}

function startEdit() {
  editing.value = true
}

function cancelEdit() {
  editing.value = false
  load()
}

function addRow() {
  rows.value.push({ noInput: '', noHidden: false, text: '', noLabel: '' })
}

function removeRow(index: number) {
  rows.value.splice(index, 1)
}

function move(index: number, delta: number) {
  const target = index + delta
  if (target < 0 || target >= rows.value.length) return
  const list = rows.value
  const [item] = list.splice(index, 1)
  list.splice(target, 0, item)
}

async function save() {
  const title = form.title.trim()
  // 编号：勾了「不显示」→ 空串；填了自定义 → 用它；都没填 → null（后端自动编号）
  const items = rows.value
    .filter((r) => r.text.trim() !== '')
    .map((r) => ({
      no: r.noHidden ? '' : (r.noInput.trim() === '' ? null : r.noInput.trim()),
      text: r.text.trim()
    }))
  if (items.length === 0) {
    ElMessage.warning('至少保留一条内容')
    return
  }
  const ok = await ElMessageBox.confirm(
    `确认保存「${title || DEFAULT_TITLE}」这 ${items.length} 条内容？小程序将立即生效。`,
    '保存确认',
    { type: 'warning' }
  ).catch(() => false)
  if (!ok) return
  saving.value = true
  try {
    const result = await saveSafetyRules(title, form.footer.trim(), items)
    ElMessage.success(`已保存 ${result.count} 条`)
    editing.value = false
    await load()
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void load()
  void loadBg()
})
</script>

<style scoped>
.safety-page {
  min-height: calc(100vh - 96px);
  padding: 20px 16px 28px;
  box-sizing: border-box;
  background-repeat: no-repeat;
  background-position: center;
  background-size: cover;
  border-radius: 6px;
}

.doc {
  max-width: 860px;
  margin: 0 auto;
  padding: 30px 44px 26px;
  /* 不做白色卡片：文字直接压在背景图上 */
  background: transparent;
  border: none;
  border-radius: 8px;
}

.doc-head {
  text-align: center;
  padding-bottom: 14px;
  border-bottom: 2px solid rgba(255, 255, 255, 0.9);
}

.doc-title {
  font-family: 'SimHei', 'Microsoft YaHei', 'PingFang SC', sans-serif;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 3px;
  line-height: 1.6;
  color: #fff;
  /* 标题支持后台手动换行 */
  white-space: pre-wrap;
  word-break: break-word;
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.9), 0 0 2px rgba(0, 0, 0, 0.9);
}

.doc-sub {
  margin-top: 8px;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.88);
  letter-spacing: 1px;
  text-shadow: 0 1px 4px rgba(0, 0, 0, 0.9);
}

/* 编辑态：标题输入框与标题同字号居中，改完保存即对小程序生效 */
.title-input {
  max-width: 620px;
  margin: 0 auto;
}

.title-input :deep(.el-input__inner) {
  font-family: 'SimHei', 'Microsoft YaHei', 'PingFang SC', sans-serif;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 2px;
  text-align: center;
  height: 46px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 16px 0 6px;
}

.toolbar .spacer {
  flex: 1;
}

.hint {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.78);
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.85);
}

.rules {
  margin: 18px 0 0;
  padding: 0;
  list-style: none;
  counter-reset: rule;
}

.rule {
  display: flex;
  align-items: flex-start;
  padding: 11px 0;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.28);
}

.rule:last-child {
  border-bottom: none;
}

.rule-no {
  flex: none;
  width: 30px;
  height: 30px;
  margin-right: 14px;
  border-radius: 50%;
  background: #fff;
  color: #b3261e;
  font-family: 'Times New Roman', serif;
  font-size: 15px;
  font-weight: 700;
  line-height: 30px;
  text-align: center;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.35);
}

.rule-text {
  flex: 1;
  font-size: 16px;
  line-height: 1.95;
  color: #fff;
  text-align: justify;
  letter-spacing: 0.4px;
  /* 支持后台手动换行 */
  white-space: pre-wrap;
  word-break: break-word;
  text-shadow: 0 1px 5px rgba(0, 0, 0, 0.9), 0 0 2px rgba(0, 0, 0, 0.85);
}

/* 不显示编号时内容顶格 */
.rule.no-number .rule-text {
  padding-left: 0;
}

.hidden-file {
  display: none;
}

.edit-no {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  width: 96px;
  flex: none;
}

.edit-no .no-input {
  width: 84px;
}

.edit-no .no-check {
  margin-right: 0;
}

.edit-no :deep(.el-checkbox__label) {
  font-size: 12px;
  padding-left: 4px;
}

.doc-foot {
  margin-top: 20px;
  padding-top: 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.3);
  font-size: 13px;
  line-height: 1.8;
  color: rgba(255, 255, 255, 0.92);
  text-align: right;
  text-shadow: 0 1px 4px rgba(0, 0, 0, 0.85);
}

.doc-foot.muted {
  margin-top: 6px;
  padding-top: 0;
  border-top: none;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.7);
}

.editor {
  margin-top: 16px;
}

.edit-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 12px 0;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.28);
}

.edit-row :deep(.el-textarea) {
  flex: 1;
}

.edit-ops {
  flex: none;
  display: flex;
  align-items: center;
  padding-top: 4px;
}

.loading {
  padding: 60px 0;
  text-align: center;
  font-size: 14px;
  color: rgba(255, 255, 255, 0.85);
}

.empty {
  padding: 40px 0;
  text-align: center;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.8);
}
</style>
