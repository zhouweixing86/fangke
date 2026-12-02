<template>
  <view class="page">
    <view class="sheet">
      <view class="title">{{ data?.title || '二三五处安全作业“十个必须”' }}</view>
      <view class="meta">更新日期 {{ data?.updatedAt || '-' }}</view>

      <view v-if="loading" class="hint">加载中…</view>
      <view v-else-if="!items.length" class="hint">内容加载失败，请下拉重试</view>

      <view v-for="(item, index) in items" :key="item.id || index" class="rule">
        <view v-if="item.noLabel !== ''" class="no">{{ item.noLabel || item.sortNo || index + 1 }}</view>
        <text class="text">{{ item.title }}</text>
      </view>
    </view>

    <view class="foot">{{ data?.footer || DEFAULT_FOOTER }}</view>
  </view>
</template>

<script setup lang="ts">
import { onPullDownRefresh, onShow } from '@dcloudio/uni-app'
import { ref } from 'vue'
import { safetyRules } from '@/api'

interface RuleItem {
  id: number
  sortNo: number
  title: string
}

/** 与后端 SafetyRules.FOOTER 保持一致；后台配置过就用配置值 */
const DEFAULT_FOOTER = '进入厂区作业前请逐条确认，违反者按本单位安全管理规定处理。'

const data = ref<{ title: string; footer: string; updatedAt: string } | null>(null)
const items = ref<RuleItem[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const result = await safetyRules()
    data.value = { title: result.title, footer: result.footer || '', updatedAt: result.updatedAt }
    items.value = result.items || []
  } catch {
    // 首次失败给空列表，页面提示下拉重试
  } finally {
    loading.value = false
  }
}

onShow(load)
onPullDownRefresh(async () => {
  await load()
  uni.stopPullDownRefresh()
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #f5f6f8;
  padding: 20rpx 24rpx 40rpx;
  box-sizing: border-box;
}
.sheet {
  background: #ffffff;
  border-radius: 16rpx;
  padding: 30rpx 26rpx;
}
.title {
  white-space: pre-wrap;
  font-size: 34rpx;
  font-weight: 600;
  color: #1a1a1a;
  line-height: 1.5;
}
.meta {
  margin-top: 8rpx;
  font-size: 23rpx;
  color: #999;
}
.hint {
  padding: 60rpx 0;
  text-align: center;
  font-size: 26rpx;
  color: #999;
}
.rule {
  display: flex;
  align-items: flex-start;
  margin-top: 24rpx;
}
.no {
  flex: none;
  width: 40rpx;
  height: 40rpx;
  margin-right: 16rpx;
  border-radius: 20rpx;
  background: #eaf3fe;
  color: #b3261e;
  font-size: 24rpx;
  line-height: 40rpx;
  text-align: center;
}
.text {
  flex: 1;
  font-size: 28rpx;
  line-height: 1.7;
  color: #303133;
  /* 支持后台手动换行 */
  white-space: pre-wrap;
  word-break: break-word;
}
.foot {
  margin-top: 24rpx;
  padding: 0 8rpx;
  font-size: 24rpx;
  line-height: 1.6;
  color: #909399;
}
</style>
