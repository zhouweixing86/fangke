<template>
  <div class="safety-panel">
    <div class="head">
      <span class="title">{{ title }}</span>
      <span v-if="updatedAt" class="meta">更新 {{ updatedAt }}</span>
    </div>
    <div v-if="loading" class="placeholder">加载中…</div>
    <div v-else-if="!items.length" class="placeholder">暂无内容</div>
    <ol v-else class="list">
      <li v-for="item in items" :key="item.no">{{ item.title }}</li>
    </ol>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getSafetyRules } from '@/api'

/**
 * 安全作业「十个必须」展示面板（只读）。
 *
 * <p>用在登录页：不登录也能看到，进门前先亮明安全要求。
 * 内容与小程序、管理端「安全须知」同源（`GET /api/public/safety-rules`）。
 */
const title = ref('二三五处安全作业“十个必须”')
const updatedAt = ref('')
const items = ref<{ no: number; title: string }[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const result = await getSafetyRules()
    title.value = result.title || title.value
    updatedAt.value = result.updatedAt || ''
    items.value = result.items || []
  } catch {
    // 接口异常时面板留空，不阻塞登录
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.safety-panel {
  width: 100%;
  max-width: 720px;
  margin: 0 auto;
  padding: 16px 20px 14px;
  box-sizing: border-box;
  background: rgba(255, 255, 255, 0.96);
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.12);
}
.head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-color-primary);
}
.meta {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.list {
  margin: 8px 0 0;
  padding-left: 20px;
  max-height: 32vh;
  overflow-y: auto;
}
.list li {
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  margin-bottom: 2px;
}
.placeholder {
  padding: 12px 0;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
  text-align: center;
}
</style>
