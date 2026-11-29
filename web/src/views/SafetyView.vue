<template>
  <div class="page-card">
    <div class="head">
      <div>
        <div class="title">{{ data?.title || '二三五处安全作业“十个必须”' }}</div>
        <div class="sub text-muted">
          版本 {{ data?.version || '-' }} · 更新日期 {{ data?.updatedAt || '-' }}
          <span v-if="loading"> · 加载中…</span>
        </div>
      </div>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </div>

    <el-table v-loading="loading" :data="data?.items || []" border stripe>
      <el-table-column label="序号" width="80" align="center">
        <template #default="{ row }">
          <span class="no">{{ row.no }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="内容" />
    </el-table>

    <div class="tip text-muted">
      本页内容与小程序「安全作业十个必须」同源（后端 <code>SafetyRules</code>），修改文案只需改后端一处。
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { getSafetyRules, type SafetyRulesView } from '@/api'

const data = ref<SafetyRulesView | null>(null)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    data.value = await getSafetyRules()
  } finally {
    loading.value = false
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
  margin-bottom: 14px;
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
.tip {
  margin-top: 12px;
  font-size: 12px;
}
</style>
