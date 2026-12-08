<template>
  <view class="page">
    <!-- 订阅消息授权必须由用户点击触发（微信限制），所以做成一条可点的横幅 -->
    <view v-if="needSub" class="sub-bar" @click="onSubscribe">
      <text class="sub-text">开启「审批结果」微信通知，通过/驳回第一时间知道</text>
      <text class="sub-btn">开启</text>
    </view>

    <!-- 分类页签常驻：某个分类没有单子时也要能切回来 -->
    <view class="chips">
      <view v-for="tab in tabs" :key="tab.name" class="chip" :class="{ active: active === tab.name }"
        @click="switchTab(tab.name)">{{ tab.label }}</view>
    </view>

    <view v-if="loading" class="hint">加载中…</view>

    <!-- 空态：对照江苏院小程序「无预约」样式 -->
    <view v-else-if="!list.length" class="empty">
      <view class="empty-line" />
      <text class="empty-text">{{ active === 'all' ? '无预约' : '本分类暂无预约' }}</text>
      <view class="empty-line" />
      <button class="empty-btn" @click="goBooking">去预约</button>
    </view>

    <template v-else>
      <view v-for="item in list" :key="item.appointmentNo" class="card" @click="open(item)">
        <view class="card-head">
          <text class="name">{{ item.visitorName }}</text>
          <text class="tag" :class="tagClass(item.status)">{{ item.statusText }}</text>
        </view>
        <view class="line">
          {{ item.visitDate }}
          <text v-if="item.startTime">{{ item.startTime.slice(11, 16) }}—{{ item.endTime.slice(11, 16) }}</text>
          <text v-else>{{ item.periodText || '' }}</text>
        </view>
        <view class="line muted">{{ item.purpose || '事由未填' }}</view>
        <view class="line muted">
          <text>{{ item.company || '个人' }}</text>
        </view>
        <view v-if="item.mateCount" class="line muted">随行 {{ item.mateCount }} 人</view>
        <view class="line muted">单号 {{ item.appointmentNo }}</view>
        <view v-if="canShowQr(item)" class="card-foot">
          <button class="qr-btn" @click.stop="open(item)">出示通行码</button>
        </view>
        <view v-if="canCancel(item)" class="card-foot">
          <button class="cancel-btn" :loading="cancellingNo === item.appointmentNo"
            @click.stop="cancel(item)">{{ cancellingNo === item.appointmentNo ? '取消中…' : '取消申请' }}</button>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { onPullDownRefresh, onShareAppMessage, onShow } from '@dcloudio/uni-app'
import { ref } from 'vue'
import { cancelAppointment, myAppointments } from '@/api'
import type { AppointmentView } from '@/api/types'
import { auth } from '@/store/auth'
import { ensureVisitorLogin } from '@/utils/visitor'
import { confirm as confirmBox, accumulateSubscribe, isSubscribeAccepted, markSubscribeResult, showToast } from '@/utils/ui'

/**
 * 分类页签（2026-12-08 甲方口径）：全部 / 待审批 / 已审批 / 已签离 / 已撤销。
 *
 * 后端状态码见 docs/10 §5.1：
 * 10 草稿、20 待一级、25 待二级、30 已通过、35 可通行、40 已签到、50 已签离、
 * 60 已驳回、70 已过期、80 已撤回、90 已撤销。
 * 「已审批」= 审批已有结论（通过/可通行/在访/驳回/过期），「已撤销」含撤回。
 */
const tabs: { label: string; name: string; statuses: number[] }[] = [
  { label: '全部', name: 'all', statuses: [] },
  { label: '待审批', name: 'pending', statuses: [10, 20, 25] },
  { label: '已审批', name: 'approved', statuses: [30, 35, 40, 60, 70] },
  { label: '已签离', name: 'out', statuses: [50] },
  { label: '已撤销', name: 'revoked', statuses: [80, 90] }
]
const active = ref('all')
const list = ref<AppointmentView[]>([])
const loading = ref(false)

/** 订阅消息（docs/26 B1）：模板 ID 来自构建环境变量，没配就不显示入口 */
const SUB_RESULT = import.meta.env.VITE_WX_SUB_RESULT || ''
const SUB_COOLDOWN_MS = 12 * 3600 * 1000
const needSub = ref(false)

function refreshNeedSub() {
  if (!SUB_RESULT || list.value.length === 0) {
    needSub.value = false
    return
  }
  const last = Number(uni.getStorageSync('wx_sub_result_at') || 0)
  // 已长期同意过的用户不再显示横幅，靠静默累积补额度
  needSub.value = !isSubscribeAccepted(SUB_RESULT) && Date.now() - last > SUB_COOLDOWN_MS
}

/** 微信要求 requestSubscribeMessage 必须由用户点击触发，不能页面加载时自动调 */
function onSubscribe() {
  // #ifdef MP-WEIXIN
  uni.requestSubscribeMessage({
    tmplIds: [SUB_RESULT],
    success: (res: Record<string, string>) => {
      markSubscribeResult(SUB_RESULT, res?.[SUB_RESULT])
    },
    complete: () => {
      // 无论同意还是拒绝，12 小时内不再打扰
      uni.setStorageSync('wx_sub_result_at', Date.now())
      needSub.value = false
    }
  })
  // #endif
  // #ifndef MP-WEIXIN
  needSub.value = false
  // #endif
}

function tagClass(status: number) {
  if (status === 35 || status === 40) return 'tag--ok'
  if (status === 20 || status === 25) return 'tag--warn'
  if (status === 60 || status === 70 || status === 90) return 'tag--danger'
  return 'tag--info'
}

function goBooking() {
  uni.navigateTo({ url: '/pages/visitor/new' })
}

function open(item: AppointmentView) {
  uni.navigateTo({ url: '/pages/visitor/appointment?no=' + item.appointmentNo })
}

/** 已审批（可通行/已入/在访）就能出示二维码；二维码在详情页展示 */
function canShowQr(item: AppointmentView) {
  return item.status === 30 || item.status === 35 || item.status === 40
}

/** 待审批 / 已批准但未通行时允许取消 */
function canCancel(item: AppointmentView) {
  return item.status === 20 || item.status === 25 || item.status === 30
}

const cancellingNo = ref('')

async function cancel(item: AppointmentView) {
  if (cancellingNo.value) return
  const ok = await confirmBox('取消后需要重新提交申请才能再次进入，确认取消？', '取消申请')
  if (!ok) return
  cancellingNo.value = item.appointmentNo
  try {
    await cancelAppointment(item.appointmentNo, '访客主动取消')
    showToast('已取消')
    await load()
  } catch (e: any) {
    showToast(e?.message || '取消失败')
  } finally {
    cancellingNo.value = ''
  }
}

function switchTab(name: string) {
  active.value = name
  load()
}

/** 静默一键登录：没有 token 或还没绑定访客档案（subjectId=0）时重新登录 */
async function ensureLogin() {
  try {
    await ensureVisitorLogin()
  } catch {
    // 未登录也允许浏览（首次来访还没提交过预约）
  }
}

async function load() {
  if (!auth.token) {
    list.value = []
    return
  }
  loading.value = true
  try {
    const params: Record<string, unknown> = { page: 1, size: 50 }
    const tab = tabs.find((t) => t.name === active.value)
    if (tab && tab.statuses.length) params.statuses = tab.statuses.join(',')
    const result = await myAppointments(params)
    list.value = result.list
  } catch {
    list.value = []
  } finally {
    loading.value = false
  }
}

onShow(async () => {
  await ensureLogin()
  // 已同意过的用户：每次进页面静默补一条额度（不弹窗），抵近长期订阅
  accumulateSubscribe([SUB_RESULT])
  await load()
  refreshNeedSub()
})

onPullDownRefresh(async () => {
  await ensureLogin()
  await load()
  uni.stopPullDownRefresh()
})

onShareAppMessage(() => ({
  title: '我的访客预约',
  path: '/pages/visitor/index'
}))
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #fdf3f2;
  padding: 20rpx 24rpx 40rpx;
  box-sizing: border-box;
}

/* 订阅消息授权横幅（可点） */
.sub-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16rpx;
  padding: 18rpx 22rpx;
  background: #fff7e6;
  border-radius: 14rpx;
}
.sub-text {
  flex: 1;
  font-size: 25rpx;
  color: #8a5300;
  line-height: 1.5;
}
.sub-btn {
  margin-left: 16rpx;
  padding: 8rpx 22rpx;
  border-radius: 28rpx;
  background: #f0a020;
  color: #ffffff;
  font-size: 25rpx;
}

.hint {
  text-align: center;
  color: #9aa1ad;
  font-size: 32rpx;
  padding-top: 160rpx;
}

.empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 20rpx;
  padding-top: 60rpx;
  flex-wrap: wrap;
}

.empty-line {
  width: 180rpx;
  height: 1rpx;
  background: #2b3a55;
  opacity: 0.6;
}

.empty-text {
  font-size: 40rpx;
  color: #2b3a55;
  letter-spacing: 4rpx;
}

.empty-btn {
  width: 100%;
  margin-top: 60rpx;
  height: 88rpx;
  line-height: 88rpx;
  border-radius: 44rpx;
  background: #b3261e;
  color: #ffffff;
  font-size: 34rpx;
}

.empty-btn::after {
  border: none;
}

.chips {
  display: flex;
  gap: 12rpx;
  margin-bottom: 16rpx;
  overflow-x: auto;
}

.chip {
  padding: 10rpx 18rpx;
  border-radius: 28rpx;
  background: #ffffff;
  color: #646566;
  font-size: 30rpx;
  white-space: nowrap;
}

.chip.active {
  background: #b3261e;
  color: #ffffff;
}

.card {
  background: #ffffff;
  border-radius: 16rpx;
  padding: 24rpx 26rpx;
  margin-bottom: 16rpx;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10rpx;
}

.name {
  font-size: 36rpx;
  font-weight: 600;
  color: #1f2329;
}

.tag {
  font-size: 26rpx;
  padding: 4rpx 14rpx;
  border-radius: 20rpx;
}

.tag--ok {
  background: #e7f7ee;
  color: #17a34a;
}

.tag--warn {
  background: #fff4e5;
  color: #d97706;
}

.tag--danger {
  background: #fdecec;
  color: #d93026;
}

.tag--info {
  background: #f1f3f5;
  color: #6b7280;
}

.line {
  font-size: 30rpx;
  color: #4a5160;
  line-height: 1.7;
}

.muted {
  color: #8a9099;
}

.card-foot {
  margin-top: 16rpx;
  display: flex;
  justify-content: flex-end;
}

.qr-btn {
  height: 64rpx;
  line-height: 64rpx;
  padding: 0 28rpx;
  margin: 0;
  border-radius: 32rpx;
  background: #b3261e;
  color: #ffffff;
  font-size: 28rpx;
}

.qr-btn::after {
  border: none;
}

.cancel-btn {
  margin-top: 12rpx;
  height: 72rpx;
  line-height: 72rpx;
  border-radius: 36rpx;
  background: #ffffff;
  color: #b3261e;
  border: 2rpx solid #b3261e;
  font-size: 28rpx;
}

.cancel-btn::after {
  border: none;
}
</style>
