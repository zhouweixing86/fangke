import http from './http'
import type {
  AccessReport,
  AdminUserRow,
  AppointmentRow,
  ApprovalConfig,
  ApprovalTemplateView,
  RoleOption,
  MyNotification,
  VisitDict,
  VisitDictType,
  VisitRegisterRow,
  AuditOptions,
  AuditRow,
  BlacklistEnforceResult,
  BlacklistRow,
  DeptView,
  DeviceCapabilityRow,
  DeviceView,
  DispatchResult,
  EmployeeFace,
  EmployeeView,
  EventMedia,
  EventRow,
  GateOption,
  GateRow,
  GuardDashboard,
  GuardReviewDetail,
  ReviewRow,
  ImportResult,
  JobCodeOption,
  JobRunLogRow,
  LoginResult,
  NotificationRow,
  OnsiteRow,
  PageResult,
  PendingRow,
  PermissionItem,
  QrIssueResult,
  QrVerifyResult,
  ReportDailyResult,
  ReportOverview,
  RoleRow,
  SyncBatch,
  SyncBatchItem,
  VisitorReport,
  TrafficDetail,
  TrafficRow,
  VehicleEventRow,
  VehiclePlateSnapshot,
  WxBindingRow,
  ApprovalRecordRow,
  VehiclePlateSyncResult,
  VehiclePlatePushState,
  VehicleMqttStatus,
  VehicleMqttLogRow,
  BroadcastStatus,
  BroadcastLogRow
} from './types'

/** 响应拦截器已解包 ApiResponse，这里只做类型断言。 */
const get = <T>(url: string, params?: Record<string, unknown>) =>
  http.get(url, { params }) as unknown as Promise<T>
const post = <T>(url: string, data?: unknown, params?: Record<string, unknown>) =>
  http.post(url, data, { params }) as unknown as Promise<T>
const put = <T>(url: string, data?: unknown) => http.put(url, data) as unknown as Promise<T>
const del = <T>(url: string) => http.delete(url) as unknown as Promise<T>

/* ---------------- 认证 ---------------- */

export const login = (username: string, password: string) =>
  post<LoginResult>('/auth/login', { username, password })

/* ---------------- 门点 ---------------- */

export const listGates = () => get<GateRow[]>('/admin/gate')
export const createGate = (data: Record<string, unknown>) => post<GateRow>('/admin/gate', data)
export const updateGate = (id: number, data: Record<string, unknown>) =>
  put<GateRow>(`/admin/gate/${id}`, data)
export const updateGateStatus = (id: number, status: number) =>
  put<GateRow>(`/admin/gate/${id}/status`, { status })

/* ---------------- 设备 ---------------- */

/** 不传 gateId 返回全部门点的设备（多门点部署必须能看到所有门） */
export const listDevices = (gateId?: number, channel?: string) =>
  get<DeviceView[]>('/admin/device', {
    ...(gateId ? { gateId } : {}),
    ...(channel ? { channel } : {})
  })
export const getDevice = (id: number) => get<DeviceView>(`/admin/device/${id}`)

/** 补/改设备档案：名称、型号、出入口方向、所属门点、备注 */
export const updateDevice = (id: number, data: Record<string, unknown>) =>
  put<DeviceView>(`/admin/device/${id}`, data)

/** 删除设备档案（登记错了/换下来的旧机器；最近 5 分钟有心跳的会被拒绝） */
export const deleteDevice = (id: number) => del<{ deleted: boolean }>(`/admin/device/${id}`)

/** 远程开门：指令随设备下一次心跳下发（通常 30 秒内） */
export const openDeviceDoor = (id: number) => post<{ opened: boolean }>(`/admin/device/${id}/door/open`)

/** 能力矩阵：换设备/交接时确认这台机器能做什么 */
export const getDeviceCapabilities = (id: number) =>
  get<DeviceCapabilityRow[]>(`/admin/device/${id}/capabilities`)

/** 行人终端残留名单清理：把「平台下发过、现在不该在」的人逐个删掉（PULL 协议没有清空指令） */
export const cleanupDevicePersons = (id: number) =>
  post<{
    deviceSn: string
    expected: number
    tracked: number
    removed: string[]
    failed: string[]
    missing: string[]
  }>(`/admin/device/${id}/person-cleanup`)

/* ---------------- 设备远程管理（平台直连设备 9090） ---------------- */

export interface DeviceRemoteInfo {
  deviceId: number
  deviceSn: string
  ip?: string
  localAdminUrl: string
  reachable: boolean
  unreachableReason?: string
  version?: Record<string, unknown>
}

export const deviceRemoteInfo = (id: number) =>
  get<DeviceRemoteInfo>(`/admin/device/${id}/remote/info`)
export const deviceRemoteParameters = (id: number) =>
  get<Record<string, unknown>>(`/admin/device/${id}/remote/parameters`)
export const deviceRemoteTime = (id: number) =>
  get<{ deviceTime?: string; platformTime?: string }>(`/admin/device/${id}/remote/time`)
/** 直连开闸：秒级生效，要求平台与设备同网 */
export const deviceRemoteOpen = (id: number) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/open`)
export const deviceRemoteSyncTime = (id: number) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/sync-time`)
export const deviceRemoteTip = (id: number, data: { msg: string; color?: number; playId?: number }) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/tip`, data)
export const deviceRemoteSnapshot = (id: number) =>
  post<{ image?: string }>(`/admin/device/${id}/remote/snapshot`)
export const deviceRemoteGateHold = (id: number, data: { enabled: boolean; minutes?: number }) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/gate-hold`, data)
export const deviceRemoteReboot = (id: number) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/reboot`)
/** 允许远程切换的安全开关（白名单） */
export const deviceRemoteSwitches = (id: number) =>
  get<Record<string, string>>(`/admin/device/${id}/remote/switches`)
export const deviceRemoteSetSwitches = (id: number, data: Record<string, boolean>) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/switches`, data)
/** 二维码核验接线：把设备 thirdQrUrl 指到平台（扫码后回来问平台） */
export const deviceRemoteApplyQrConfig = (id: number) =>
  post<{ qrPushUrl: string; appliedNow: boolean; appliedNowError?: string; queuedDevices: number }>(
    `/admin/device/${id}/remote/qr-config`
  )
export const deviceRemoteRestore = (id: number) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/restore`)
/** 从设备本地名单删掉一条（清理孤儿名单/换人时用） */
export const deviceRemoteDeletePerson = (id: number, data: { idno: string; usertype?: string }) =>
  post<Record<string, unknown>>(`/admin/device/${id}/remote/person/delete`, data)

/* ---------------- 设备心跳下发（云端可用，延迟一个心跳周期） ---------------- */

export interface DeviceCommandRow {
  id: number
  cmdType: string
  cmdText: string
  status: number
  statusText: string
  retryCount: number
  errorMsg: string
  createdAt: string
  finishedAt: string
}

export interface DeviceCommandStatus {
  deviceId: number
  deviceSn: string
  online: boolean
  lastHeartbeat: string
  heartSeconds: number
  pending: number
  /** 平台期望的设备开关（0/1），不是从设备读回的实时值 */
  overrides: Record<string, number>
  allowedParams: string[]
  /** 平台下发给设备的二维码核验地址（为空表示没配公网地址） */
  qrPushUrl?: string
  commands: DeviceCommandRow[]
}

export interface DeviceCommandResult {
  deviceSn: string
  cmdType: string
  cmdText: string
  queued: boolean
  pending: number
  queuedAt: string
  hint: string
  overrides?: Record<string, number>
  qrPushUrl?: string
  thirdOpenDoorLocal?: number
}

/** 心跳下发总览：在线、待执行数、平台期望参数、最近指令结果 */
export const deviceCmdStatus = (id: number) => get<DeviceCommandStatus>(`/admin/device/${id}/cmd`)
export const deviceCmdOpen = (id: number) => post<DeviceCommandResult>(`/admin/device/${id}/cmd/open`)
export const deviceCmdSyncTime = (id: number) =>
  post<DeviceCommandResult>(`/admin/device/${id}/cmd/sync-time`)
export const deviceCmdSyncParams = (id: number) =>
  post<DeviceCommandResult>(`/admin/device/${id}/cmd/sync-params`)
/** 二维码核验接线：参数下发里带上 thirdQrUrl（云端也能用） */
export const deviceCmdQrConfig = (id: number) =>
  post<DeviceCommandResult>(`/admin/device/${id}/cmd/qr-config`)
/** 改安全开关：存平台期望值 + 排队一次参数下发 */
export const deviceCmdSetParams = (id: number, data: Record<string, boolean>) =>
  post<DeviceCommandResult>(`/admin/device/${id}/cmd/params`, data)

/* ---------------- 车闸 MQTT 通道（docs/22） ---------------- */

export const vehicleMqttStatus = () => get<VehicleMqttStatus>('/admin/vehicle/mqtt')
export const vehicleMqttReconnect = () => post<VehicleMqttStatus>('/admin/vehicle/mqtt/reconnect')
export const vehicleMqttLogs = (limit = 50) =>
  get<VehicleMqttLogRow[]>('/admin/vehicle/mqtt/logs', { limit })
export const vehicleMqttClearLogs = () => del<{ cleared: boolean }>('/admin/vehicle/mqtt/logs')
/** 下发/更新车牌到相机（相机识别到就在白名单里 → 开门） */
export const vehicleMqttAddPlate = (data: {
  deviceSn: string
  plateNo: string
  beginTime?: string
  endTime?: string
}) => post<Record<string, unknown>>('/admin/vehicle/mqtt/plate', data)
/** 从相机删除车牌 */
export const vehicleMqttDeletePlate = (deviceSn: string, plateNo: string) =>
  del<Record<string, unknown>>(
    `/admin/vehicle/mqtt/plate?deviceSn=${encodeURIComponent(deviceSn)}&plateNo=${encodeURIComponent(plateNo)}`
  )
/** 发原始报文（协议探测/联调） */
export const vehicleMqttRaw = (data: { deviceSn: string; payload: string }) =>
  post<Record<string, unknown>>('/admin/vehicle/mqtt/raw', data)
/** 使能下行回执：之后每条下行相机都会回 errCode，便于确认下发是否被接受 */
export const vehicleMqttEnableReply = (deviceSn: string) =>
  post<Record<string, unknown>>(
    `/admin/vehicle/mqtt/enable-reply?deviceSn=${encodeURIComponent(deviceSn)}`
  )
/** 人工远程开闸（车闸相机，走 MQTT）；带车牌会记进该人的通行记录 */
export const vehicleMqttOpen = (deviceSn: string, plateNo?: string) =>
  post<Record<string, unknown>>('/admin/vehicle/mqtt/open', { deviceSn, plateNo })
/** 立即对齐某台相机车牌（不等定时对账） */
export const vehicleMqttSync = (deviceSn: string) =>
  post<Record<string, unknown>>(
    `/admin/vehicle/mqtt/sync?deviceSn=${encodeURIComponent(deviceSn)}`
  )
/** 强制同步：让相机清空本地名单与放行规则后按平台数据全量重推（纠正相机上被人工导入的名单） */
export const vehicleMqttForceResync = (deviceSn: string) =>
  post<Record<string, unknown>>(
    `/admin/vehicle/mqtt/force-resync?deviceSn=${encodeURIComponent(deviceSn)}`
  )
/** 强制同步全部车闸：逐台清空重推，离线的跳过并说明原因 */
export const vehicleMqttForceResyncAll = () =>
  post<{
    deviceTotal: number
    succeeded: number
    devices: Array<{ deviceSn: string; deviceName?: string; status: string; error?: string }>
  }>('/admin/vehicle/mqtt/force-resync-all')
/** 最近一次失败回执（相机 errCode≠0），page 上直接提示 */
export const vehicleMqttLastFailure = (deviceSn?: string) =>
  get<{ failure: VehicleMqttLogRow | null; reply: VehicleMqttLogRow | null }>(
    '/admin/vehicle/mqtt/last-failure',
    deviceSn ? { deviceSn } : undefined
  )
/** 全量对齐：把平台当前车牌推给所有车闸相机 */
export const vehicleMqttImport = (gateId?: number) =>
  post<{ plateTotal: number; devices: unknown[] }>('/admin/vehicle/mqtt/import', undefined, gateId ? { gateId } : undefined)

/* ---------------- 员工 ---------------- */

export const listDepts = () => get<DeptView[]>('/admin/dept')

export const createDept = (data: Record<string, unknown>) =>
  post<DeptView>('/admin/dept', data)

export const updateDept = (id: number, data: Record<string, unknown>) =>
  put<DeptView>(`/admin/dept/${id}`, data)

export const deleteDept = (id: number) => del<void>(`/admin/dept/${id}`)

export const listEmployees = (params: Record<string, unknown>) =>
  get<PageResult<EmployeeView>>('/admin/employee', params)

/** 员工名单导出（含人脸照片，手机号/身份证号明文；仅管理员）；传 ids 则只导出勾选的 */
export const exportEmployees = (ids?: number[]) =>
  http.get('/admin/employee/export', {
    params: ids && ids.length ? { ids: ids.join(',') } : undefined,
    responseType: 'blob'
  }) as unknown as Promise<Blob>

/** 批量删除（可恢复，进「删除历史」） */
export const batchDeleteEmployees = (ids: number[]) =>
  post<{ deleted: number; failed: number; errors: string[] }>('/admin/employee/batch-delete', { ids })

/** 批量恢复在职：部门和岗位可重新选择（非必填） */
export const batchRestoreEmployees = (ids: number[], deptId?: number | null, title?: string | null) =>
  post<{ deleted: number; failed: number; errors: string[] }>('/admin/employee/batch-restore', {
    ids,
    deptId: deptId ?? null,
    title: title ?? null
  })

/** 批量彻底删除（仅删除历史）：不可恢复 */
export const batchPurgeEmployees = (ids: number[]) =>
  post<{ deleted: number; failed: number; errors: string[] }>('/admin/employee/batch-purge', { ids })

export const createEmployee = (data: Record<string, unknown>) =>
  post<EmployeeView>('/admin/employee', data)

export const updateEmployee = (id: number, data: Record<string, unknown>) =>
  put<EmployeeView>(`/admin/employee/${id}`, data)

export const stopEmployee = (id: number) => del<void>(`/admin/employee/${id}`)

/** 物理删除（整改第 7 项）：先撤销授权并从设备删名单，再删档案，不可恢复 */
export const purgeEmployee = (id: number) => del<void>(`/admin/employee/${id}/permanent`)

/** 恢复在职：状态改回在职并把授权/名单重新下发（等价于重新新增一遍） */
export const enableEmployee = (id: number) => post<EmployeeView>(`/admin/employee/${id}/enable`)

/** 员工名单下发：入职即自动同步，这里是手动补偿（排查"员工刷不开"时用） */
export const syncEmployee = (id: number) =>
  post<{ employees: number; grants: number; devices: number; success: number; fail: number; message: string }>(
    `/admin/employee/${id}/sync`
  )

/** 一键全量：在岗员工全部下发、停用员工全部撤销 */
export const syncAllEmployees = () =>
  post<{ employees: number; grants: number; devices: number; success: number; fail: number; message: string }>(
    '/admin/employee/sync-all'
  )

export const importEmployees = (file: File) => {
  const form = new FormData()
  form.append('file', file)
  return http.post('/admin/employee/import', form, {
    headers: { 'Content-Type': 'multipart/form-data' }
  }) as unknown as Promise<ImportResult>
}

export const uploadEmployeeFace = (id: number, file: File) => {
  const form = new FormData()
  form.append('file', file)
  return http.post(`/admin/employee/${id}/face`, form, {
    headers: { 'Content-Type': 'multipart/form-data' }
  }) as unknown as Promise<EmployeeFace>
}

export const listEmployeeFaces = (id: number) =>
  get<EmployeeFace[]>(`/admin/employee/${id}/face/history`)

/* ---------------- 审批配置 ---------------- */

export const getApprovalConfig = () => get<ApprovalConfig>('/admin/approval/config')
export const updateApprovalConfig = (data: Record<string, unknown>) =>
  put<ApprovalConfig>('/admin/approval/config', data)

/* ---------------- 审批模板（多级 + 抄送，V24） ---------------- */

export const listApprovalTemplates = () =>
  get<ApprovalTemplateView[]>('/admin/approval/template')
export const approvalRoles = () => get<RoleOption[]>('/admin/approval/template/roles')
export const createApprovalTemplate = (data: Record<string, unknown>) =>
  post<ApprovalTemplateView>('/admin/approval/template', data)
export const updateApprovalTemplate = (id: number, data: Record<string, unknown>) =>
  put<ApprovalTemplateView>(`/admin/approval/template/${id}`, data)
export const toggleApprovalTemplate = (id: number, enabled: boolean) =>
  put<ApprovalTemplateView>(`/admin/approval/template/${id}/enabled`, { enabled })
export const deleteApprovalTemplate = (id: number) =>
  del<void>(`/admin/approval/template/${id}`)

/* ---------------- 我的消息（管理端消息中心） ---------------- */

export const listMyNotifications = (params: Record<string, unknown>) =>
  get<PageResult<MyNotification>>('/admin/notification/mine', params)
export const myUnreadCount = () =>
  get<{ unread: number }>('/admin/notification/mine/unread-count')
export const readMyNotification = (id: number) =>
  post<void>(`/admin/notification/mine/${id}/read`)
export const readAllMyNotifications = () =>
  post<{ updated: number }>('/admin/notification/mine/read-all')

/* ---------------- 预约 / 授权下发 ---------------- */

export const listAppointments = (params: Record<string, unknown>) =>
  get<PageResult<AppointmentRow>>('/admin/appointment', params)

export const getAppointment = (id: number) => get<AppointmentRow>(`/admin/appointment/${id}`)

export const dispatchAppointment = (appointmentNo: string) =>
  post<DispatchResult>(`/admin/dispatch/${appointmentNo}`)

export const revokeGrant = (appointmentNo: string) =>
  post<DispatchResult>(`/admin/grant/${appointmentNo}/revoke`)

/* ---------------- 黑名单 ---------------- */

export const listBlacklist = (params: Record<string, unknown>) =>
  get<PageResult<BlacklistRow>>('/admin/blacklist', params)

export const createBlacklist = (data: Record<string, unknown>) =>
  post<{ id: number }>('/admin/blacklist', data)

export const updateBlacklistStatus = (id: number, status: number) =>
  put<void>(`/admin/blacklist/${id}/status`, { status })

/** 立即生效（BR-B-003）：撤销在途预约授权、删设备名单、作废通行码 */
export const enforceBlacklist = (id: number) =>
  post<BlacklistEnforceResult>(`/admin/blacklist/${id}/enforce`)

/* ---------------- 动态二维码 ---------------- */

export const issueAppointmentQr = (appointmentNo: string) =>
  post<QrIssueResult>(`/admin/appointment/${appointmentNo}/qr`)

export const currentAppointmentQr = (appointmentNo: string) =>
  get<{ code: string; expireAt: string; status: number } | null>(`/admin/appointment/${appointmentNo}/qr`)

export const revokeAppointmentQr = (appointmentNo: string) =>
  post<{ revoked: number }>(`/admin/appointment/${appointmentNo}/qr/revoke`)

export const issueGuardQr = (appointmentNo: string) =>
  post<QrIssueResult>(`/guard/appointment/${appointmentNo}/qr`)

export const verifyGuardQr = (code: string) => post<QrVerifyResult>('/guard/qr/verify', { code })

/* ---------------- 通行记录 ---------------- */

export const listEvents = (params: Record<string, unknown>) =>
  get<PageResult<EventRow>>('/admin/access/event', params)

export const listEventMedia = (eventId: number) =>
  get<EventMedia[]>(`/admin/access/event/${eventId}/media`)

/* ---------------- 下发批次 ---------------- */

export const listBatches = (params: Record<string, unknown>) =>
  get<PageResult<SyncBatch>>('/admin/sync/batch', params)

export const listBatchItems = (id: number, params: Record<string, unknown>) =>
  get<PageResult<SyncBatchItem>>(`/admin/sync/batch/${id}/items`, params)

/* ---------------- 账号与角色 ---------------- */

export const listRoles = () => get<RoleRow[]>('/admin/roles')

/* ---------------- 角色与权限（C-73） ---------------- */

/** 可分配的页面权限清单 */
export const rolePermissions = () => get<PermissionItem[]>('/admin/roles/permissions')
export const createRole = (data: Record<string, unknown>) =>
  post<{ id: number }>('/admin/roles', data)
export const updateRole = (id: number, data: Record<string, unknown>) =>
  put<void>(`/admin/roles/${id}`, data)
export const deleteRole = (id: number) => del<void>(`/admin/roles/${id}`)

/* ---------------- 部门二维码（原角色二维码，整改第 11 项） ---------------- */
// 角色二维码页面已下线：统一改为按部门生成二维码，扫码获得该部门的审批身份。

/* ---------------- 审批台账（C-80） ---------------- */

export const listApprovalRecords = (params: Record<string, unknown>) =>
  get<PageResult<ApprovalRecordRow>>('/admin/approval/records', params)
export const exportApprovalRecords = (params: Record<string, unknown>) =>
  http.get('/admin/approval/records/export', { params, responseType: 'blob' }) as unknown as Promise<Blob>

/* ---------------- 微信身份（绑定）管理（C-77） ---------------- */

export const listWxBindings = (keyword?: string) =>
  get<WxBindingRow[]>('/admin/wx-bindings', { keyword })
export const revokeWxRole = (bindingId: number, roleCode: string) =>
  del<void>(`/admin/wx-bindings/${bindingId}/roles/${roleCode}`)
export const revokeWxBinding = (bindingId: number) =>
  del<void>(`/admin/wx-bindings/${bindingId}`)

/* ---------------- 来访登记 + 基础字典（V26） ---------------- */

export const visitDictOptions = () =>
  get<Record<VisitDictType, VisitDict[]>>('/admin/visit/dict/options')
export const listVisitDict = (type: VisitDictType) =>
  get<VisitDict[]>('/admin/visit/dict', { type })
export const createVisitDict = (data: Record<string, unknown>) =>
  post<{ id: number }>('/admin/visit/dict', data)
export const updateVisitDict = (id: number, data: Record<string, unknown>) =>
  put<void>(`/admin/visit/dict/${id}`, data)
export const deleteVisitDict = (id: number) => del<void>(`/admin/visit/dict/${id}`)

export const listVisitRegisters = (params: Record<string, unknown>) =>
  get<PageResult<VisitRegisterRow>>('/admin/visit/register', params)
export const createVisitRegister = (data: Record<string, unknown>) =>
  post<{ id: number }>('/admin/visit/register', data)
export const leaveVisitRegister = (id: number) =>
  post<VisitRegisterRow>(`/admin/visit/register/${id}/leave`)
/** 导出 CSV（带 Authorization，前端用 Blob 下载） */
export const exportVisitRegisters = (params: Record<string, unknown>) =>
  http.get('/admin/visit/register/export', { params, responseType: 'blob' }) as unknown as Promise<Blob>

export const listAdminUsers = (params: Record<string, unknown>) =>
  get<PageResult<AdminUserRow>>('/admin/user', params)

export const createAdminUser = (data: Record<string, unknown>) =>
  post<{ id: number }>('/admin/user', data)

export const updateAdminUser = (id: number, data: Record<string, unknown>) =>
  put<void>(`/admin/user/${id}`, data)

export const resetUserPassword = (id: number, newPassword: string) =>
  put<void>(`/admin/user/${id}/password`, { newPassword })

export const updateUserStatus = (id: number, status: number) =>
  put<void>(`/admin/user/${id}/status`, { status })

export const changeOwnPassword = (oldPassword: string, newPassword: string) =>
  put<void>('/admin/user/me/password', { oldPassword, newPassword })

/* ---------------- 审计日志 ---------------- */

export const listAudit = (params: Record<string, unknown>) =>
  get<PageResult<AuditRow>>('/admin/audit', params)

export const auditOptions = () => get<AuditOptions>('/admin/audit/options')

/* ---------------- 报表 ---------------- */

export const reportOverview = (params: Record<string, unknown>) =>
  get<ReportOverview>('/admin/report/overview', params)

export const reportDaily = (params: Record<string, unknown>) =>
  get<ReportDailyResult>('/admin/report/daily', params)

export const reportVisitor = (params: Record<string, unknown>) =>
  get<VisitorReport>('/admin/report/visitor', params)

export const reportAccess = (params: Record<string, unknown>) =>
  get<AccessReport>('/admin/report/access', params)

/** 报表导出 CSV（概览 + 逐日明细） */
export const exportReport = (params: Record<string, unknown>) =>
  http.get('/admin/report/export', { params, responseType: 'blob' }) as unknown as Promise<Blob>

/* ---------------- 运维（定时任务 / 通知） ---------------- */

export const listJobLog = (params: Record<string, unknown>) =>
  get<PageResult<JobRunLogRow>>('/admin/job/log', params)

export const listJobCodes = () => get<JobCodeOption[]>('/admin/job/codes')

export const runJob = (code: string) =>
  post<{ jobCode: string; affected: number }>(`/admin/job/${code}/run`)

export const listNotifications = (params: Record<string, unknown>) =>
  get<PageResult<NotificationRow>>('/admin/notification', params)

/* ---------------- 保安工作台 ---------------- */

export const guardDashboard = () => get<GuardDashboard>('/guard/dashboard')

/** 保安可操作门点（人工开门要先选门；保安无 ADMIN 权限，走 /guard/gate） */
export const listGuardGates = () => get<GateOption[]>('/guard/gate')

/* ---------------- 预约审核（单级：管理端） ---------------- */

export const guardReviewTodo = (params: Record<string, unknown>) =>
  get<PageResult<ReviewRow>>('/guard/approval/todo', params)

export const guardReviewCount = () => get<{ pending: number }>('/guard/approval/count')

export const guardReviewDetail = (taskId: number) =>
  get<GuardReviewDetail>(`/guard/approval/${taskId}`)

export const guardReviewPass = (taskId: number, data: Record<string, unknown>) =>
  post<{ appointmentNo: string; status: number; statusText: string; dispatchStarted: boolean }>(
    `/guard/approval/${taskId}/pass`,
    data
  )

export const guardReviewReject = (taskId: number, comment: string) =>
  post<void>(`/guard/approval/${taskId}/reject`, { comment })
export const guardOnsite = (params: Record<string, unknown>) =>
  get<PageResult<OnsiteRow>>('/guard/visit/onsite', params)
export const guardPending = (params: Record<string, unknown>) =>
  get<PageResult<PendingRow>>('/guard/appointment/pending', params)
export const guardRemind = (appointmentNo: string) =>
  post<{ remaining: number }>(`/guard/appointment/${appointmentNo}/remind`)
export const guardOpenDoor = (payload: {
  appointmentNo?: string
  employeeId?: number
  gateId?: number
  reason?: string
}) => post<{ opened: boolean; devices: number }>('/guard/door/open', payload)
export const guardCheckout = (appointmentNo: string) =>
  post<void>(`/guard/visit/${appointmentNo}/checkout`)

/* ---------------- 车辆记录（C-68） ---------------- */

export const listVehicleEvents = (params: Record<string, unknown>) =>
  get<PageResult<VehicleEventRow>>('/admin/vehicle/event', params)

/* ---------------- 车闸相机车牌名单（docs/18，厂商协议待接入） ---------------- */

/** 车牌清单快照：员工白名单 + 当天已授权访客（平台侧"应该下发什么"） */
/** 车牌名单快照；带 deviceSn 时附带这台相机的下发时间与回执状态 */
export const getVehiclePlates = (gateId?: number, deviceSn?: string) =>
  get<VehiclePlateSnapshot>('/admin/vehicle/plate', {
    ...(gateId ? { gateId } : {}),
    ...(deviceSn ? { deviceSn } : {})
  })

/** 下发车牌名单到车闸相机；云车场启用时走 visitor_sync 差分下发 */
export const syncVehiclePlates = (gateId?: number) =>
  post<VehiclePlateSyncResult>('/admin/vehicle/plate/sync', undefined, gateId ? { gateId } : undefined)

/** 车闸车牌下发状态：车场侧已收到的车牌快照（docs/19） */
export const getVehiclePlatePushState = () =>
  get<VehiclePlatePushState>('/admin/vehicle/plate/push-state')

/* ---------------- 通行记录（C-69：行人 + 车辆合并） ---------------- */

export const trafficSummary = (params: Record<string, unknown>) =>
  get<PageResult<TrafficRow>>('/admin/traffic/summary', params)

export const trafficDetail = (personNo: string, date: string) =>
  get<TrafficDetail>(`/admin/traffic/${encodeURIComponent(personNo)}/detail`, { date })

/** 通行汇总导出 CSV（与列表同筛选口径，一人一天一行） */
export const exportTrafficSummary = (params: Record<string, unknown>) =>
  http.get('/admin/traffic/summary/export', { params, responseType: 'blob' }) as unknown as Promise<Blob>
/* ---------------- 公共信息（无需登录） ---------------- */

export interface SafetyRuleItem {
  id: number
  /** 展示序号，从 1 开始（后端字段名 sortNo，不是 no） */
  sortNo: number
  title: string
}

export interface SafetyRulesView {
  title: string
  /** 底部提示语（整改第 18 项，后台可改） */
  footer: string
  version: string
  updatedAt: string
  items: SafetyRuleItem[]
}

/** 安全作业「十个必须」：与小程序共用同一份后端配置（改文案只改后端 SafetyRules） */
export const getSafetyRules = () => get<SafetyRulesView>('/public/safety-rules')
/** 管理端：安全作业十个必须（可编辑） */
export interface SafetyRuleAdminItem {
  id: number
  no: number
  /** 展示用编号：空串表示不显示编号 */
  noLabel?: string
  title: string
}

export interface SafetyRulesAdminView {
  title: string
  /** 底部提示语（留空=用默认文案） */
  footer: string
  updatedAt: string
  items: SafetyRuleAdminItem[]
}

export const getSafetyRulesAdmin = () => get<SafetyRulesAdminView>('/admin/safety/rules')

export const saveSafetyRules = (title: string, footer: string,
                                items: { no: string | null; text: string }[]) =>
  put<{ count: number; title: string; footer: string; updatedAt: string }>('/admin/safety/rules', {
    title,
    footer,
    items
  })
/* ---------------- 登录页背景图（C-119） ---------------- */

export interface LoginBgInfo {
  configured: boolean
  version: string
  updatedAt: string
}

/** 登录页用：判断是否配置了背景图（无需登录） */
export const getLoginBgInfo = () => get<LoginBgInfo>('/public/login-bg/info')

/** 管理端（运维中心）用 */
export const getLoginBgAdmin = () => get<LoginBgInfo>('/admin/login-bg')

export const uploadLoginBg = (contentType: string, base64: string) =>
  post<LoginBgInfo>('/admin/login-bg', { contentType, base64 })

export const resetLoginBg = () => del<LoginBgInfo>('/admin/login-bg')

/* ---------------- 语音播报（docs/03 C-132） ---------------- */

export const broadcastStatus = () => get<BroadcastStatus>('/admin/broadcast/status')

export const broadcastLogs = (date?: string, limit = 100) =>
  get<BroadcastLogRow[]>('/admin/broadcast/log', { date, limit })

export const broadcastStats = (date?: string) =>
  get<Record<string, number>>('/admin/broadcast/stats', { date })

export const broadcastTest = (text: string) => post<BroadcastLogRow>('/admin/broadcast/test', { text })

export const broadcastSaveSettings = (data: Record<string, unknown>) =>
  put<void>('/admin/broadcast/settings', data)

/* ---------------- 部门二维码（整改第 11 项，替代角色二维码） ---------------- */

export interface DeptQrRow {
  deptId: number
  deptName: string
  /** 未生成过二维码时为空 */
  token: string | null
  status: number | null
  createdAt: string | null
  /** 已绑定人数：为 0 时该部门区域的申请无人可批 */
  bindCount: number
}

export const listDeptQr = () => get<DeptQrRow[]>('/admin/dept-qr')

/** 生成／重置：重置后旧码立即失效 */
export const regenerateDeptQr = (deptId: number) =>
  post<DeptQrRow>(`/admin/dept-qr/${deptId}/regenerate`)

/** 小程序码（未配置 AppID 时 configured=false，前端回退链接二维码） */
export const fetchDeptQrWxacode = (deptId: number) =>
  get<{ configured: boolean; imageBase64: string | null; hint: string | null }>(
    `/admin/dept-qr/${deptId}/wxacode`
  )
/* ---------------- 界面素材（logo / 安全须知背景 / 侧边栏背景） ---------------- */

export const getAssetInfo = (slot: string) =>
  get<{ slot: string; configured: boolean; version: string; updatedAt: string }>(`/admin/asset/${slot}`)

export const uploadAsset = (slot: string, contentType: string, base64: string) =>
  post<{ configured: boolean; version: string }>(`/admin/asset/${slot}`, { contentType, base64 })

export const resetAsset = (slot: string) =>
  del<{ configured: boolean; version: string }>(`/admin/asset/${slot}`)

/** 图片直链（不走 axios，直接给 img src 用） */
export const publicAssetUrl = (slot: string, version = '') =>
  `/api/public/asset/${slot}${version ? `?v=${version}` : ''}`
