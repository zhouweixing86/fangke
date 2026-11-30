<template>
  <div class="safety-panel">
    <div class="head">
      <div class="title">{{ title }}</div>
      <span v-if="updatedAt" class="meta">更新 {{ updatedAt }}</span>
    </div>
    <div v-if="loading" class="placeholder">加载中…</div>
    <div v-else-if="!items.length" class="placeholder">暂无内容</div>
    <ol v-else class="list">
      <li v-for="(item, index) in items" :key="item.id || index">
        <span class="no">{{ item.sortNo || index + 1 }}</span>
        <span class="text">{{ item.title }}</span>
      </li>
    </ol>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getSafetyRules } from '@/api'
import type { SafetyRuleItem } from '@/api'

/**
 * 安全作业「十个必须」展示面板（只读）。
 *
 * <p>用在登录页：不登录也能看到，进门前先亮明安全要求。
 * 内容与小程序、管理端「安全须知」同源（`GET /api/public/safety-rules`）。
 */
const title = ref('二三五处安全作业“十个必须”')
const updatedAt = ref('')
const items = ref<SafetyRuleItem[]>([])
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
  position: relative;
  text-align: center;
  padding-bottom: 10px;
  border-bottom: 2px solid #b3261e;
}
.title {
  font-family: 'SimHei', 'Microsoft YaHei', 'PingFang SC', sans-serif;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.5;
  letter-spacing: 2px;
  color: #1a1a1a;
}
.meta {
  position: absolute;
  right: 0;
  bottom: 3px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.list {
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
  max-height: 32vh;
  overflow-y: auto;
}
.list li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 3px 0;
  font-size: 12.5px;
  line-height: 1.75;
  color: var(--el-text-color-regular);
}
.no {
  flex: none;
  width: 18px;
  height: 18px;
  margin-top: 2px;
  border-radius: 50%;
  background: #b3261e;
  color: #fff;
  font-size: 11px;
  line-height: 18px;
  text-align: center;
}
.text {
  flex: 1;
  text-align: justify;
}
.placeholder {
  padding: 12px 0;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
  text-align: center;
}
</style>
