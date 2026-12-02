export interface PageResult<T> {
  total: number
  page: number
  size: number
  list: T[]
}

/** 移动端（访客/员工）登录结果 */
export interface AppLoginResult {
  token: string
  role: 'APP_EMPLOYEE' | 'APP_VISITOR'
  subjectId: number
  name: string
  phoneMask: string
  expiresInSeconds: number
}

/** 管理端登录结果 */
export interface AdminLoginResult {
  token: string
  username: string
  displayName: string
  roles: string[]
  expiresInSeconds: number
}

/** 可选门点（访客预约时选从哪个门进） */
export interface GateOption {
  id: number
  gateCode: string
  gateName: string
  gateTypeText: string
}

/** 基础字典项（预约页的事由/区域下拉，C-75） */
export interface VisitDictOption {
  id: number
  name: string
  sort: number
}

export interface AppMe {
  role: string
  subjectId: number
  name: string
  phoneMask: string
  personNo?: string
  deptName?: string
  title?: string
  company?: string
  /** 访客：0 未采集人脸 1 已采集 */
  faceStatus?: number
}

export interface AppointmentMate {
  name: string
  idCardMask: string
  main: boolean
}

export interface AppointmentView {
  appointmentNo: string
  status: number
  statusText: string
  source: number
  visitorName: string
  visitorIdCardMask: string
  visitorType: string
  purpose: string
  /** 备注（C-131 出入库台账字段） */
  remark?: string | null
  /** 来访区域（C-75） */
  areaId?: number | null
  areaName?: string
  visitPhoneMask: string
  department: string
  gateId?: number
  gateName?: string
  gateScope?: number
  gateScopeText?: string
  appliedGateNames?: string[]
  approvedGateNames?: string[]
  startTime: string
  endTime: string
  visitDate: string
  mateMode: number
  mateModeText: string
  mates: AppointmentMate[]
  canCancel: boolean
  createdAt: string
  /** 来访公司 / 职务 / 时段文案 / 车牌 / 同行人数（V19 起返回） */
  company?: string
  position?: string
  periodText?: string
  plateNo?: string
  mateCount?: number
  /** 访客是否申请二维码开门 */
  qrRequested?: boolean
  /** 审批人是否同意二维码开门（同意后访客端才能取码） */
  qrApproved?: boolean
  qrApprovedAt?: string
}

export interface QrIssueResult {
  code: string
  appointmentNo: string
  expireAt: string
  expireAtEpoch: number
  ttlSeconds: number
  /** PNG 的 Base64（不含 data: 前缀），后端渲染，三端通用 */
  qrImage?: string | null
}

export interface QrVerifyResult {
  allowed: boolean
  reason: string
  appointmentNo: string | null
  visitorName: string | null
  idCardMask: string | null
  visitorType: string | null
  purpose: string | null
  employeeName: string | null
  validFrom: string | null
  validTo: string | null
}

export interface TodoView {
  taskId: number
  level: number
  nodeName?: string
  /** 审批科室（申请单所属部门名称）：列表直接显示它 */
  deptName?: string
  appointmentNo: string
  visitorName: string
  idCardMask: string
  purpose: string
  startTime: string
  endTime: string
}

/** 「已审批」（C-76）：微信审批人处理过的任务 */
export interface MyApprovalDone {
  taskId: number
  level: number
  nodeName: string
  appointmentNo: string
  visitorName: string
  purpose: string
  action: number
  actionText: string
  comment: string
  actedAt: string
}

/** 扫码预览：这是哪个角色的二维码 */
export interface BindPreview {
  roleName: string
  roleCode: string
}

/** 扫码绑定结果：直接带回新 token */
export interface BindResult {
  roleName: string
  roles: string[]
  login: {
    token: string
    role: string
    subjectId: number
    name: string
    openid?: string
    roleCodes?: string[]
    approver?: boolean
  }
}

export interface ApprovalAction {
  action: number
  actionText: string
  operatorId: string
  comment: string
  at: string
}

export interface ApprovalDetail {
  taskId: number
  level: number
  nodeName?: string
  /** 审批科室（申请单所属部门名称） */
  deptName?: string
  status: number
  statusText: string
  appointmentNo: string
  appointmentStatus: number
  appointmentStatusText: string
  visitorName: string
  idCardMask: string
  visitorType: string
  purpose: string
  visitPhoneMask: string
  startTime: string
  endTime: string
  gates: ApprovalGateAssignment | null
  canAct: boolean
  actions: ApprovalAction[]
  /** 访客是否申请二维码开门（true 时审批页显示「同意二维码开门」开关） */
  qrRequested?: boolean
  /** 当前是否已同意二维码开门 */
  qrApproved?: boolean
  /** 随行人员（跟随申请人一次放行，不单独刷证） */
  mates?: Array<{ name: string; phoneMask: string }>
}

/** 审批页门点选择：可选门点 + 访客申请集合 + 当前批准集合 */
export interface ApprovalGateAssignment {
  gateScope: number
  selectable: ApprovalGateOption[]
  appliedGateIds: number[]
  approvedGateIds: number[]
}

export interface ApprovalGateOption {
  id: number
  name: string
}

export interface PassResult {
  appointmentNo: string
  status: number
  statusText: string
  needSecondLevel: boolean
  dispatchStarted: boolean
}

export interface NotificationItem {
  id: number
  templateCode: string
  title: string
  content: string
  bizType: string
  bizNo: string
  read: boolean
  readAt: string
  createdAt: string
}

export interface DeviceView {
  id: number
  deviceSn: string
  mac: string
  deviceName: string
  model: string
  firmware: string
  direction: number
  directionText: string
  gateId: number
  gateName: string
  channel: string
  ip: string
  online: boolean
  lastHeartbeat: string
  personCount: number
  capacity: number
  remark: string
}

export interface EventRow {
  id: number
  eventTime: string
  deviceSn: string
  direction: number
  directionText: string
  identifyType: number
  identifyTypeText: string
  personNo: string
  personName: string
  resultStatus: number
  resultText: string
  source: number
  sourceText: string
  hasMedia: boolean
}

export interface EventMedia {
  id: number
  mediaType: number
  ossKey: string
  expireAt: string
  url: string
}

export interface BlacklistRow {
  id: number
  targetType: number
  targetTypeText: string
  targetMask: string
  reason: string
  validFrom: string
  validTo: string
  status: number
  statusText: string
  createdAt: string
}

export interface ReportOverview {
  from: string
  to: string
  appointments: number
  approved: number
  rejected: number
  pending: number
  withdrawn: number
  checkins: number
  onsiteNow: number
  events: number
  eventPass: number
  eventFail: number
  avgApprovalMinutes: number
  approvalRate: number
  eventPassRate: number
}

export interface ReportDaily {
  date: string
  appointments: number
  checkins: number
  eventPass: number
  eventFail: number
}

export interface GuardDashboard {
  onsite: number
  pendingApproval: number
  devicesOnline: number
  devicesTotal: number
  todayCheckins: number
  deviceStatusText: string
}

export interface OnsiteRow {
  appointmentNo: string
  visitorName: string
  idCardMask: string
  purpose: string
  checkinAt: string
  endTime: string
  overdue: boolean
}

export interface PendingRow {
  appointmentNo: string
  visitorName: string
  idCardMask: string
  purpose: string
  source: number
  sourceText: string
  startTime: string
  endTime: string
  createdAt: string
}

/* ---------------- 管理端审核（单级，管理端账号） ---------------- */

/** 待审核列表行 */
export interface ReviewRow {
  taskId: number
  level: number
  /** 节点名称（多级审批，V24） */
  nodeName?: string
  appointmentNo: string
  visitorName: string
  idCardMask: string
  purpose: string
  startTime: string
  endTime: string
}

export interface ReviewGateOption {
  id: number
  name: string
}

/** 审核详情：门点选择 + 二维码开门申请 + 审批轨迹 */
export interface ReviewDetail {
  taskId: number
  level: number
  /** 节点名称（多级审批，V24） */
  nodeName?: string
  status: number
  statusText: string
  appointmentNo: string
  appointmentStatus: number
  appointmentStatusText: string
  visitorName: string
  idCardMask: string
  visitorType: string
  purpose: string
  visitPhoneMask: string
  startTime: string
  endTime: string
  gates: {
    gateScope: number
    selectable: ReviewGateOption[]
    appliedGateIds: number[]
    approvedGateIds: number[]
  } | null
  canAct: boolean
  actions: {
    action: number
    actionText: string
    operatorId: string
    operatorType: number
    comment: string
    gates: string[]
    at: string
  }[]
  /** 访客是否申请二维码开门 */
  qrRequested?: boolean
  /** 当前是否已同意二维码开门 */
  qrApproved?: boolean
  /** 本节点是否允许调整门点 */
  allowEditGates?: boolean
  /** 本节点是否允许审批二维码 */
  allowQr?: boolean
  /** 随行人员（跟随申请人一次放行，不单独刷证） */
  mates?: Array<{ name: string; phoneMask: string }>
}

/** 管理端消息中心（审批抄送） */
export interface MyNotification {
  id: number
  title: string
  content: string
  templateCode: string
  bizNo: string
  read: boolean
  createdAt: string
}

export interface DispatchResult {
  batchId: number
  batchNo: string
  total: number
  success: number
  fail: number
  status: number
  message: string
}
