<template>
  <el-dialog v-model="visible" :title="title" width="480px" append-to-body>
    <div class="tip">勾选需要导出的列，确定后按所选列生成 Excel。</div>
    <el-checkbox-group v-model="selected" class="cols">
      <el-checkbox v-for="col in columns" :key="col" :value="col" :label="col">{{ col }}</el-checkbox>
    </el-checkbox-group>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="loading" @click="confirm">确定导出</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'

/**
 * 动态导出选列（整改第 21 项）：勾选列后点确定导出。
 *
 * <p>选择按 storageKey 记在浏览器本地，下次导出默认沿用上次的勾选；
 * 列清单由调用方传入，只放页面上看得见的列（工号/编码这类已隐藏的字段不进候选）。
 */
const props = defineProps<{
  modelValue: boolean
  title?: string
  columns: string[]
  /** localStorage 键，按报表区分；不传则不记忆 */
  storageKey?: string
  loading?: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: [columns: string[]]
}>()

const visible = ref(props.modelValue)
const selected = ref<string[]>([])

watch(
  () => props.modelValue,
  (open) => {
    visible.value = open
    if (open) {
      selected.value = restore()
    }
  }
)

watch(visible, (open) => emit('update:modelValue', open))

/** 记住上次选择：过滤掉已经不存在的列，首次进入默认全选。 */
function restore(): string[] {
  if (!props.storageKey) return [...props.columns]
  try {
    const saved = JSON.parse(localStorage.getItem(props.storageKey) || '[]')
    if (Array.isArray(saved) && saved.length) {
      const valid = saved.filter((c) => props.columns.includes(c as string)) as string[]
      if (valid.length) return valid
    }
  } catch {
    // 存的内容坏了就当没存过
  }
  return [...props.columns]
}

function confirm() {
  if (selected.value.length === 0) {
    return
  }
  if (props.storageKey) {
    localStorage.setItem(props.storageKey, JSON.stringify(selected.value))
  }
  emit('confirm', [...selected.value])
  visible.value = false
}
</script>

<style scoped>
.tip {
  font-size: 13px;
  color: #909399;
  margin-bottom: 12px;
}

.cols {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
  max-height: 320px;
  overflow-y: auto;
}
</style>
