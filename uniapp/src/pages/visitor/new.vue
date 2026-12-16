<template>
  <view class="page">
    <view class="sheet">
      <view class="sheet-title">
        <text class="dot" />
        <text>来访人员信息</text>
      </view>

      <picker :range="visitTypes" :value="typeIndex" @change="onType">
        <view class="row">
          <text class="label required">来访类型</text>
          <view class="row-value">
            <text :class="form.visitorType ? '' : 'ph'">{{ form.visitorType || '请选择' }}</text>
            <text class="arrow">›</text>
          </view>
        </view>
      </picker>

      <picker mode="date" :value="form.date" :start="minDate" :end="maxDate" @change="onDate">
        <view class="row">
          <text class="label required">来访日期</text>
          <view class="row-value">
            <text :class="form.date ? '' : 'ph'">{{ form.date || '请选择' }}</text>
            <text class="arrow">›</text>
          </view>
        </view>
      </picker>

      <view class="row">
        <text class="label required">开始时间</text>
        <picker mode="time" :value="form.startTime" @change="onStartTime">
          <view class="row-value">
            <text>{{ form.startTime }}</text>
            <text class="arrow">›</text>
          </view>
        </picker>
      </view>

      <!-- 跨天预约（整改 L13）：结束日期与来访日期不同时才需要改 -->
      <view class="row">
        <text class="label">结束日期</text>
        <picker mode="date" :value="form.endDate || form.date" :start="form.date" :end="maxDate"
          @change="onEndDate">
          <view class="row-value">
            <text>{{ form.endDate || form.date }}</text>
            <text class="arrow">›</text>
          </view>
        </picker>
      </view>

      <view class="row">
        <text class="label required">结束时间</text>
        <picker mode="time" :value="form.endTime" @change="onEndTime">
          <view class="row-value">
            <text>{{ form.endTime }}</text>
            <text class="arrow">›</text>
          </view>
        </picker>
      </view>

      <view class="row">
        <text class="label required">姓名</text>
        <input v-model="form.name" class="input" placeholder="请填写您的姓名" />
      </view>

      <view class="row">
        <text class="label required">手机号</text>
        <input v-model="form.phone" class="input" type="number" maxlength="11" placeholder="请填写您的手机号" />
      </view>

      <view class="row">
        <text class="label required">身份证号</text>
        <input v-model="form.idCard" class="input" maxlength="18" placeholder="必填，到闸机需刷身份证进门" />
      </view>

      <view class="row">
        <text class="label">单位/个人</text>
        <input v-model="form.company" class="input" placeholder="选填，请填写您的单位或个人名称" />
      </view>

      <view class="row">
        <text class="label">车牌号</text>
        <input v-model="form.plateNo" class="input" maxlength="16" placeholder="请填写乘坐车辆牌照" />
      </view>

      <!-- 只有多个门点时才让访客选；单个门点直接默认那一个 -->
      <template v-if="gates.length > 1">
        <picker :range="gateOptions" :value="gateIndex" @change="onGateScope">
          <view class="row">
            <text class="label">通行门点</text>
            <view class="row-value">
              <text>{{ gateOptions[gateIndex] }}</text>
              <text class="arrow">›</text>
            </view>
          </view>
        </picker>

        <view v-if="gateScope === 1" class="gate-list">
          <label v-for="g in gates" :key="g.id" class="gate-item">
            <checkbox :value="String(g.id)" :checked="selectedGateIds.includes(g.id)" @click="toggleGate(g.id)" />
            <text>{{ g.gateName }}</text>
          </label>
        </view>
      </template>

      <!-- 来访区域：基础字典 AREA，访客到园区哪个区域（C-75） -->
      <picker v-if="areaOptions.length" :range="areaOptions" :value="areaIndex < 0 ? 0 : areaIndex" @change="onArea">
        <view class="row">
          <text class="label">来访区域</text>
          <view class="row-value">
            <text :class="form.areaId ? '' : 'ph'">
              {{ form.areaId ? areaOptions[areaIndex] : '请选择' }}
            </text>
            <text class="arrow">›</text>
          </view>
        </view>
      </picker>

      <!-- 来访事由：基础字典 CAUSE（决定审批部门），必选 -->
      <picker v-if="causeOptions.length" :range="causeOptions" :value="causeIndex < 0 ? 0 : causeIndex"
        @change="onCause">
        <view class="row">
          <text class="label required">来访事由</text>
          <view class="row-value">
            <text :class="form.causeId ? '' : 'ph'">
              {{ form.causeId ? causeOptions[causeIndex] : '请选择' }}
            </text>
            <text class="arrow">›</text>
          </view>
        </view>
      </picker>

      <view class="purpose">
        <text class="label">具体说明</text>
        <textarea v-model="form.purpose" class="textarea" maxlength="50" placeholder="选填，补充说明" />
        <text class="counter">{{ form.purpose.length }} / 50</text>
      </view>

      <!-- 备注（C-131）：出入库台账字段，选填 -->
      <view class="purpose">
        <text class="label">备注</text>
        <textarea v-model="form.remark" class="textarea" maxlength="100" placeholder="选填，如携带物资、需协助事项等" />
        <text class="counter">{{ form.remark.length }} / 100</text>
      </view>
    </view>

    <!-- 随行人员：选人数后展开多行，只填姓名 + 手机号（跟着主访客一起进，不单独下发） -->
    <view class="sheet">
      <view class="sheet-title">
        <text class="dot" />
        <text>随行人员</text>
      </view>

      <view class="row">
        <text class="label">随行人数</text>
        <input v-model="mateTotal" class="input" type="number" maxlength="2"
          placeholder="不含本人，如 2" @blur="syncMates" />
      </view>

      <view v-for="(mate, index) in mates" :key="index" class="mate">
        <text class="mate-index">随行人员 {{ index + 1 }}</text>
        <view class="mate-row">
          <text class="mate-label required">姓名</text>
          <input v-model="mate.name" class="input" placeholder="请填写姓名" />
        </view>
        <view class="mate-row">
          <text class="mate-label">手机号</text>
          <input v-model="mate.phone" class="input" type="number" maxlength="11" placeholder="选填" />
        </view>
      </view>

      <view v-if="mates.length === 0" class="ph tips">没有随行人员可不填</view>
      <view v-else class="ph tips">随行人员跟随本人一起进出，无需单独刷证；二维码在「我的预约」里出示</view>
    </view>

    <view class="safety-tip" @click="openSafety">
      <text class="safety-text">作业安全提示：请先阅读</text>
      <text class="safety-link">《安全作业“十个必须”》</text>
    </view>

    <view class="consent" @click="agreed = !agreed">
      <view :class="['checkbox', agreed ? 'checked' : '']">
        <text v-if="agreed" class="tick">✓</text>
      </view>
      <text class="consent-text">我已阅读并同意</text>
      <text class="consent-link" @click.stop="openPrivacy">《隐私政策》</text>
    </view>

    <button class="submit" :loading="submitting" @click="submit">提交</button>
  </view>
</template>

<script setup lang="ts">
import { onShareAppMessage, onShow } from '@dcloudio/uni-app'
import { computed, reactive, ref } from 'vue'
import { createAppointment, appDictOptions, listAppGates } from '@/api'
import type { GateOption, VisitDictOption } from '@/api/types'
import { ensureVisitorLogin, visitorOpenid } from '@/utils/visitor'
import { alert, showToast } from '@/utils/ui'

interface Mate {
  name: string
  phone: string
}

/** 来访类型：默认三项兜底，进入页面后从「基础字典 → 来访类型」拉取启用项（C-130） */
const DEFAULT_VISIT_TYPES = ['商务', '施工', '送货']
const visitTypes = ref<string[]>([...DEFAULT_VISIT_TYPES])
const typeIndex = ref(0)

const form = reactive({
  visitorType: DEFAULT_VISIT_TYPES[0],
  date: '',
  startTime: '09:00',
  endTime: '17:00',
  endDate: '',
  name: '',
  phone: '',
  idCard: '',
  company: '',
  plateNo: '',
  causeId: undefined as number | undefined,
  purpose: '',
  remark: '',
  areaId: undefined as number | undefined
})

const submitting = ref(false)
const mates = ref<Mate[]>([])
const mateTotal = ref('')

const gates = ref<GateOption[]>([])
const gateOptions = ['全部门点', '指定门点']
// 隐私政策同意（docs/26 B2）：同版本同意过就不再重复勾选
const CONSENT_VERSION = 'v1.0'
const agreed = ref(uni.getStorageSync('privacy_agreed') === CONSENT_VERSION)
const gateIndex = ref(0)
const gateScope = computed(() => (gateIndex.value === 0 ? 2 : 1))
const selectedGateIds = ref<number[]>([])

const causes = ref<VisitDictOption[]>([])
const causeOptions = computed(() => causes.value.map((c) => c.name))
const causeIndex = ref(-1)
const areas = ref<VisitDictOption[]>([])
const areaOptions = computed(() => areas.value.map((a) => a.name))
const areaIndex = ref(-1)

function pad(n: number) {
  return String(n).padStart(2, '0')
}

const today = new Date()
const minDate = today.getFullYear() + '-' + pad(today.getMonth() + 1) + '-' + pad(today.getDate())
const future = new Date(today.getTime() + 30 * 86400000)
const maxDate = future.getFullYear() + '-' + pad(future.getMonth() + 1) + '-' + pad(future.getDate())

/** 来访日期默认今天（C-130）：进页面就是当天，访客不用每次都点日期 */
form.date = minDate

/* 上次填写的内容回填（C-131）：除日期外全部带出，省得每次重新输入 */
const LAST_FORM_KEY = 'last_apply_form'

function restoreLastForm() {
  const saved = uni.getStorageSync(LAST_FORM_KEY)
  if (!saved || typeof saved !== 'object') return
  const text = (v: unknown) => (typeof v === 'string' ? v : '')
  form.name = text(saved.name)
  form.phone = text(saved.phone)
  form.idCard = text(saved.idCard)
  form.company = text(saved.company)
  form.plateNo = text(saved.plateNo)
  form.purpose = text(saved.purpose)
  form.remark = text(saved.remark)
  if (text(saved.visitorType)) form.visitorType = text(saved.visitorType)
  if (text(saved.startTime)) form.startTime = text(saved.startTime)
  if (text(saved.endTime)) form.endTime = text(saved.endTime)
  if (text(saved.endDate)) form.endDate = text(saved.endDate)
  // 来访区域是必填项，不一起带出来的话每次都要重选
  if (typeof saved.areaId === 'number') form.areaId = saved.areaId
  if (typeof saved.causeId === 'number') form.causeId = saved.causeId
  // 结束日期只在跨天时有意义：上次填的已早于今天就直接丢弃，否则提交会被校验拦住
  if (form.endDate && form.endDate < form.date) form.endDate = ''
  if (Array.isArray(saved.mates)) {
    mates.value = saved.mates
      .filter((m: unknown) => !!m && typeof (m as Mate).name === 'string')
      .map((m: Mate) => ({ name: m.name, phone: typeof m.phone === 'string' ? m.phone : '' }))
    mateTotal.value = mates.value.length ? String(mates.value.length) : ''
  }
}

function saveLastForm() {
  uni.setStorageSync(LAST_FORM_KEY, {
    visitorType: form.visitorType,
    startTime: form.startTime,
    endTime: form.endTime,
    endDate: form.endDate,
    name: form.name,
    phone: form.phone,
    idCard: form.idCard,
    company: form.company,
    plateNo: form.plateNo,
    purpose: form.purpose,
    remark: form.remark,
    areaId: form.areaId,
    causeId: form.causeId,
    mates: mates.value.map((m) => ({ name: m.name, phone: m.phone }))
  })
}

restoreLastForm()

/** 随行人数 → 自动补齐/裁剪行 */
function syncMates() {
  const total = Math.max(0, Math.min(10, Number(mateTotal.value) || 0))
  mateTotal.value = total ? String(total) : ''
  const next: Mate[] = []
  for (let i = 0; i < total; i++) {
    next.push(mates.value[i] ?? { name: '', phone: '' })
  }
  mates.value = next
}

/** 字典里的来访类型 → 下拉选项，并校正当前选中项（配置被改名/停用时不至于提交非法值） */
function applyVisitTypes(names: string[]) {
  visitTypes.value = names.length ? names : [...DEFAULT_VISIT_TYPES]
  const index = visitTypes.value.indexOf(form.visitorType)
  typeIndex.value = index >= 0 ? index : 0
  form.visitorType = visitTypes.value[typeIndex.value]
}

function onType(e: any) {
  typeIndex.value = Number(e.detail.value) || 0
  form.visitorType = visitTypes.value[typeIndex.value]
}

function onDate(e: any) {
  form.date = e.detail.value
}

function onStartTime(e: any) {
  form.startTime = e.detail.value
}

function onEndTime(e: any) {
  form.endTime = e.detail.value
}

function onEndDate(e: any) {
  form.endDate = e.detail.value
}

function onGateScope(e: any) {
  gateIndex.value = Number(e.detail.value) || 0
}

function onCause(e: any) {
  causeIndex.value = Number(e.detail.value) || 0
  form.causeId = causes.value[causeIndex.value]?.id
}

function onArea(e: any) {
  areaIndex.value = Number(e.detail.value) || 0
  form.areaId = areas.value[areaIndex.value]?.id
}

function toggleGate(id: number) {
  const index = selectedGateIds.value.indexOf(id)
  if (index >= 0) {
    selectedGateIds.value.splice(index, 1)
  } else {
    selectedGateIds.value.push(id)
  }
}

/** 被访人与被访人手机已按整改第 16 项移除：表单不再出现，也不回填 */

function openPrivacy() {
  uni.navigateTo({ url: '/pages/visitor/privacy' })
}

function openSafety() {
  uni.navigateTo({ url: '/pages/visitor/safety' })
}

async function submit() {
  if (!agreed.value) return showToast('请先阅读并同意《隐私政策》')
  if (!form.date) return showToast('请选择来访日期')
  if (!form.startTime || !form.endTime) return showToast('请选择开始时间与结束时间')
  // 跨天预约：只有结束日期与来访日期同一天时，才要求结束时间晚于开始时间
  const endDate = form.endDate || form.date
  if (endDate < form.date) return showToast('结束日期不能早于来访日期')
  if (endDate === form.date && form.endTime <= form.startTime) {
    return showToast('结束时间需晚于开始时间')
  }
  if (!form.name) return showToast('请填写姓名')
  if (!/^1\d{10}$/.test(form.phone.trim())) return showToast('请填写正确的手机号')
  // 身份证必填：访客只能刷身份证进门（不支持刷脸），没有证件号就到不了闸机
  const idCard = form.idCard.trim().toUpperCase()
  if (!idCard) return showToast('请填写身份证号（到闸机需刷身份证进门）')
  if (!/^\d{17}[0-9X]$/.test(idCard)) return showToast('身份证号需为 18 位')
  if (mates.value.some((m) => !m.name.trim())) return showToast('请填写随行人员姓名')
  const badMatePhone = mates.value.find((m) => m.phone.trim() && !/^1\d{10}$/.test(m.phone.trim()))
  if (badMatePhone) return showToast('随行人员「' + badMatePhone.name + '」手机号格式不正确')
  if (gates.value.length > 1 && gateScope.value === 1 && selectedGateIds.value.length === 0) {
    return showToast('请至少选择一个门点')
  }
  if (areaOptions.value.length > 0 && !form.areaId) return showToast('请选择来访区域')
  if (!form.causeId) return showToast('请选择来访事由')

  const useGates = gates.value.length > 1 && gateScope.value === 1
  submitting.value = true
  try {
    // 首次预约要把 openid 带上，后端据此绑定访客档案，否则「我的预约」查不到自己的单
    const openid = await visitorOpenid()
    const result = await createAppointment({
      visitorType: form.visitorType,
      purpose: form.purpose || undefined,
      remark: form.remark.trim() || undefined,
      areaId: form.areaId,
      causeId: form.causeId,
      plateNo: form.plateNo || undefined,
      company: form.company.trim() || undefined,
      groupCount: mates.value.length > 0 ? mates.value.length + 1 : undefined,
      startDate: form.date,
      startTime: form.startTime,
      endTime: form.endTime,
      endDate: form.endDate || undefined,
      gateScope: useGates ? 1 : gates.value.length === 1 ? 1 : 2,
      gateId: useGates ? selectedGateIds.value[0] : gates.value[0]?.id,
      gateIds: useGates ? selectedGateIds.value : undefined,
      visitor: {
        name: form.name.trim(),
        idCard,
        phone: form.phone.trim(),
        company: form.company.trim() || undefined
      },
      mates: mates.value.length > 0
        ? mates.value.map((m) => ({
            name: m.name.trim(),
            phone: m.phone.trim() || undefined
          }))
        : undefined,
      wxOpenid: openid || undefined,
      consentVersion: CONSENT_VERSION
    })
    uni.setStorageSync('privacy_agreed', CONSENT_VERSION)
    saveLastForm()
    await alert(
      '预约单号：' + result.appointmentNo + '\n状态：' + result.statusText +
        '\n\n二维码需审批通过后生效，且仅在 ' + form.date + ' ' + form.startTime +
        '—' + form.endTime + ' 内有效，时段外刷码不放行。',
      '提交成功'
    )
    // 提交后强制重新登录一次：拿到最新的访客档案绑定（subjectId）/ openid 归属，「我的预约」才查得到这单
    await ensureVisitorLogin(true).catch(() => undefined)
    uni.redirectTo({ url: '/pages/visitor/index' })
  } finally {
    submitting.value = false
  }
}

onShareAppMessage(() => ({
  title: '访客预约登记',
  path: '/pages/visitor/new'
}))

onShow(async () => {
  try {
    gates.value = await listAppGates()
    // 只有一个门点时直接默认它，界面上不出现选门控件
    if (gates.value.length === 1) {
      selectedGateIds.value = [gates.value[0].id]
    }
  } catch {
    // 门点拉取失败不阻塞页面，提交时再提示
  }
  try {
    const dict = await appDictOptions()
    applyVisitTypes((dict.VISITOR_TYPE ?? []).map((t) => t.name))
    areas.value = dict.AREA ?? []
    causes.value = dict.CAUSE ?? []
    if (form.causeId) {
      const ci = causes.value.findIndex((c) => c.id === form.causeId)
      causeIndex.value = ci
      if (ci < 0) form.causeId = undefined
    }
    // 回填上次选的区域：按 id 找回下标，区域被停用/删除时清空，避免提交非法值
    if (form.areaId) {
      const index = areas.value.findIndex((a) => a.id === form.areaId)
      areaIndex.value = index
      if (index < 0) form.areaId = undefined
    }
  } catch {
    // 字典拉不到就用默认的来访类型 / 不显示区域控件（后端 areaId 可选，不阻塞提交）
  }
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #fdf3f2;
  padding-bottom: 60rpx;
}

.sheet {
  margin: 0 24rpx 20rpx;
  background: #ffffff;
  border-radius: 16rpx;
  padding: 8rpx 30rpx 24rpx;
}

.sheet-title {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding: 28rpx 0 12rpx;
  font-size: 34rpx;
  font-weight: 600;
  color: #1f2329;
}

.dot {
  width: 20rpx;
  height: 20rpx;
  border-radius: 50%;
  border: 4rpx solid #b3261e;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 104rpx;
  border-bottom: 1rpx solid #f0f2f5;
}

.label {
  font-size: 34rpx;
  color: #1f2329;
  flex-shrink: 0;
}

.label.required::after {
  content: ' *';
  color: #f5222d;
}

.row-value {
  display: flex;
  align-items: center;
  gap: 8rpx;
  font-size: 34rpx;
  color: #1f2329;
}

.arrow {
  color: #b7bcc4;
  font-size: 38rpx;
}

.ph {
  color: #b7bcc4;
  font-size: 32rpx;
}

.host {
  color: #b3261e;
}

.input {
  flex: 1;
  text-align: right;
  font-size: 34rpx;
  color: #1f2329;
}

.tick {
  color: #ffffff;
  font-size: 26rpx;
  line-height: 1;
}

.gate-list {
  display: flex;
  flex-wrap: wrap;
  gap: 24rpx;
  padding: 24rpx 0;
  border-bottom: 1rpx solid #f0f2f5;
}

.gate-item {
  display: flex;
  align-items: center;
  gap: 8rpx;
  font-size: 32rpx;
  color: #1f2329;
}

.purpose {
  padding: 30rpx 0 6rpx;
}

.textarea {
  width: 100%;
  height: 170rpx;
  margin-top: 16rpx;
  font-size: 32rpx;
  color: #1f2329;
}

.counter {
  display: block;
  text-align: right;
  font-size: 26rpx;
  color: #b7bcc4;
}

.mate {
  padding: 20rpx 0;
  border-bottom: 1rpx solid #f0f2f5;
}

.mate-index {
  display: block;
  font-size: 30rpx;
  color: #b3261e;
  margin-bottom: 6rpx;
}

.mate-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 92rpx;
}

.mate-label {
  font-size: 32rpx;
  color: #4a5160;
}

.tips {
  padding: 24rpx 0 8rpx;
  text-align: center;
}

/* 隐私政策勾选：未勾选不允许提交（C-112 / docs/26 B2） */
.safety-tip {
  margin-top: 30rpx;
  text-align: center;
  font-size: 25rpx;
  color: #6b7280;
}
.safety-text {
  color: #6b7280;
}
.safety-link {
  color: #f0a020;
}

.consent {
  display: flex;
  align-items: center;
  justify-content: center;
  margin-top: 32rpx;
  font-size: 26rpx;
  color: #4a5160;
}
.checkbox {
  width: 32rpx;
  height: 32rpx;
  margin-right: 12rpx;
  border: 2rpx solid #c8cdd6;
  border-radius: 6rpx;
  display: flex;
  align-items: center;
  justify-content: center;
}
.checkbox.checked {
  background: #b3261e;
  border-color: #b3261e;
}
.tick {
  color: #ffffff;
  font-size: 22rpx;
  line-height: 1;
}
.consent-link {
  color: #b3261e;
}

/* 提交不做通栏 bar：圆角按钮居中，视觉更干净 */
.submit {
  width: 320rpx;
  height: 88rpx;
  line-height: 88rpx;
  margin: 40rpx auto 0;
  border-radius: 44rpx;
  background: #b3261e;
  color: #ffffff;
  font-size: 34rpx;
}

.submit::after {
  border: none;
}
</style>
