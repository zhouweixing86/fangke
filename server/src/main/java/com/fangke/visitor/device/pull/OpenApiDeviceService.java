package com.fangke.visitor.device.pull;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fangke.visitor.admin.repository.AdminBlacklistRepository;
import com.fangke.visitor.appointment.model.Visitor;
import com.fangke.visitor.appointment.repository.BlacklistRepository;
import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.broadcast.BroadcastService;
import com.fangke.visitor.config.AppProperties;
import com.fangke.visitor.device.model.AccessEvent;
import com.fangke.visitor.device.model.Device;
import com.fangke.visitor.device.service.AccessEventRepository;
import com.fangke.visitor.device.service.CaptureUploader;
import com.fangke.visitor.device.service.DeviceRepository;
import com.fangke.visitor.device.service.VisitRecorder;
import com.fangke.visitor.dispatch.model.AccessGrant;
import com.fangke.visitor.dispatch.repository.AccessGrantRepository;
import com.fangke.visitor.employee.model.Employee;
import com.fangke.visitor.employee.model.EmployeeFace;
import com.fangke.visitor.employee.repository.EmployeeFaceRepository;
import com.fangke.visitor.employee.repository.EmployeeRepository;
import com.fangke.visitor.gate.service.GateService;
import com.fangke.visitor.qr.service.QrTicketService;
import com.fangke.visitor.security.CryptoService;
import com.fangke.visitor.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 轮询式终端（HTTP 客户端版）的业务实现。
 *
 * <p>与九鼎设备的根本差异：<b>平台不能主动连设备</b>。所以：
 * <ul>
 *   <li>下发名单 → 入 {@code device_cmd} 队列；设备心跳时拿到 {@code action}，再回来拉数据；</li>
 *   <li>远程开门 → 入队，最快一个心跳周期生效（{@code fangke.device.pull-heart-seconds}）；</li>
 *   <li>通行记录 / 二维码 → 设备主动 POST 给我们，是实时的；</li>
 *   <li>设备端名单总数、参数、版本 → 平台拿不到（协议里没有"平台问设备"的接口）。</li>
 * </ul>
 * 详见 docs/14。
 */
@Service
public class OpenApiDeviceService {

    private static final Logger log = LoggerFactory.getLogger(OpenApiDeviceService.class);
    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 单次交付给设备的名单条数上限（避免响应体过大）。 */
    private static final int MAX_BATCH = 100;

    private final DeviceRepository deviceRepository;
    private final PullCommandRepository commandRepository;
    private final AccessGrantRepository grantRepository;
    private final VisitorRepository visitorRepository;
    private final BlacklistRepository blacklistRepository;
    private final AdminBlacklistRepository adminBlacklistRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeFaceRepository faceRepository;
    private final StorageService storageService;
    private final CryptoService crypto;
    private final AccessEventRepository accessEventRepository;
    private final VisitRecorder visitRecorder;
    private final CaptureUploader captureUploader;
    private final QrTicketService qrTicketService;
    private final GateService gateService;
    private final BroadcastService broadcastService;
    private final AppProperties props;

    public OpenApiDeviceService(DeviceRepository deviceRepository,
                                PullCommandRepository commandRepository,
                                AccessGrantRepository grantRepository,
                                VisitorRepository visitorRepository,
                                BlacklistRepository blacklistRepository,
                                AdminBlacklistRepository adminBlacklistRepository,
                                EmployeeRepository employeeRepository,
                                EmployeeFaceRepository faceRepository,
                                StorageService storageService,
                                CryptoService crypto,
                                AccessEventRepository accessEventRepository,
                                VisitRecorder visitRecorder,
                                CaptureUploader captureUploader,
                                QrTicketService qrTicketService,
                                GateService gateService,
                                BroadcastService broadcastService,
                                AppProperties props) {
        this.deviceRepository = deviceRepository;
        this.commandRepository = commandRepository;
        this.grantRepository = grantRepository;
        this.visitorRepository = visitorRepository;
        this.blacklistRepository = blacklistRepository;
        this.adminBlacklistRepository = adminBlacklistRepository;
        this.employeeRepository = employeeRepository;
        this.faceRepository = faceRepository;
        this.storageService = storageService;
        this.crypto = crypto;
        this.accessEventRepository = accessEventRepository;
        this.visitRecorder = visitRecorder;
        this.captureUploader = captureUploader;
        this.qrTicketService = qrTicketService;
        this.gateService = gateService;
        this.broadcastService = broadcastService;
        this.props = props;
    }

    /* ---------------- 设备解析 ---------------- */

    /**
     * 按设备号找设备；首次出现自动登记（channel=PULL），避免现场还要手工建档。
     */
    public Device resolveOrRegister(String deviceNo, String ip) {
        if (deviceNo == null || deviceNo.isBlank()) {
            return null;
        }
        Optional<Device> existing = deviceRepository.findBySn(deviceNo.trim());
        if (existing.isPresent()) {
            return existing.get();
        }
        Device device = new Device();
        device.setDeviceSn(deviceNo.trim());
        // mac 有唯一索引：用 SN 生成占位，等设备上报真实 mac 再更新
        device.setMac("PULL-" + deviceNo.trim());
        device.setDeviceName("新终端-" + deviceNo.trim());
        device.setChannel(Device.Channel.PULL);
        // 先进「待分配」门点：新设备落到谁家还不确定，误进 1 号门会导致名单下发错门。
        device.setGateId(gateService.unassignedGateId());
        device.setDirection(1);
        device.setIp(ip);
        device.setPort(8091);
        device.setStatus(1);
        long id = deviceRepository.register(device);
        device.setId(id);
        log.warn("自动登记轮询式终端 deviceNo={} ip={}（已放入「待分配」，请在设备管理里分配门点并补 mac/型号）",
                deviceNo, ip);
        return device;
    }

    public void touchHeartbeat(Device device, String ip) {
        deviceRepository.updateHeartbeat(device.getDeviceSn(), ip, null, LocalDateTime.now(), null, null);
    }

    /* ---------------- 心跳：决定下发哪个 action ---------------- */

    /**
     * @return 心跳响应 data：{@code {action, actionPara, heartTime}}；无事可做时 action 为 {@code "null"}
     */
    public Map<String, Object> heartbeat(Device device) {
        int heartSeconds = Math.max(5, props.getDevice().getPullHeartSeconds());
        requeueStale(device);

        String action = "null";
        Object actionPara = null;

        if (commandRepository.hasPending(device.getId(), PullCommandRepository.TYPE_OPEN_DOOR)) {
            action = "setDeviceRemoteOpen";
            // 开门没有回执接口：随心跳下发即视为完成，避免超时重排导致反复开门
            completeSimpleCommand(device.getId(), PullCommandRepository.TYPE_OPEN_DOOR,
                    "已随心跳下发，设备自行执行");
        } else if (commandRepository.hasPending(device.getId(), PullCommandRepository.TYPE_SYNC_TIME)) {
            action = "syncDeviceTime";
            claim(device, PullCommandRepository.TYPE_SYNC_TIME);
        } else if (commandRepository.hasPending(device.getId(), PullCommandRepository.TYPE_PARAM_SYNC)) {
            action = "syncDeviceParameter";
            claim(device, PullCommandRepository.TYPE_PARAM_SYNC);
        } else if (commandRepository.hasPending(device.getId(), PullCommandRepository.TYPE_ADD_PERSON)) {
            action = "addDevicWhiteInfo";
            // 不在这里 claim：设备心跳后会立刻调用 addDevicWhiteInfo 取列表，
            // 若心跳先把指令置为"执行中"，设备取到的就是空列表（2026-11-20 修复）
        } else if (commandRepository.hasPending(device.getId(), PullCommandRepository.TYPE_UPDATE_PERSON)) {
            action = "updateDeviceWhiteInfo";
        } else if (commandRepository.hasPending(device.getId(), PullCommandRepository.TYPE_DEL_PERSON)) {
            action = "delDevicWhiteList";
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("heartTime", heartSeconds);
        data.put("action", action);
        data.put("actionPara", actionPara);
        if (!"null".equals(action)) {
            log.info("心跳下发指令 device={} action={} 队列剩余={}",
                    device.getDeviceSn(), action, commandRepository.countPending(device.getId()));
        }
        return data;
    }

    private void requeueStale(Device device) {
        int timeout = Math.max(30, props.getDevice().getPullCommandTimeoutSeconds());
        int affected = commandRepository.requeueStale(device.getId(),
                LocalDateTime.now().minusSeconds(timeout), Math.max(1, props.getDevice().getMaxRetry()));
        if (affected > 0) {
            log.info("设备 {} 有 {} 条指令超时未回执，已重新排队/置失败", device.getDeviceSn(), affected);
        }
    }

    private void claim(Device device, String cmdType) {
        List<PullCommandRepository.Row> rows = commandRepository.listPending(device.getId(), cmdType, MAX_BATCH);
        if (rows.isEmpty()) {
            return;
        }
        commandRepository.markDispatching(rows.stream().map(PullCommandRepository.Row::id).toList(),
                LocalDateTime.now());
    }

    /* ---------------- 名单同步 ---------------- */

    /** getAllDeviceWhiteList：平台侧全部有效名单索引（idno + personVer）。 */
    public List<Map<String, Object>> personIndex(Device device) {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // 黑名单优先：设备开机拉全量索引时，黑名单必须出现在里面，否则会被当成"平台已删除"清掉
        for (byte[] enc : adminBlacklistRepository.findActiveIdCardTargets()) {
            String idno = decryptIdCard(enc);
            if (idno != null && seen.add(idno)) {
                list.add(indexItem(idno, 0));
            }
        }
        for (AccessGrant grant : activeGrants(device)) {
            PersonView view = build(grant);
            if (view == null || view.idno() == null || !seen.add(view.idno())) {
                continue;
            }
            list.add(indexItem(view.idno(), view.personVer()));
        }
        return list;
    }

    private Map<String, Object> indexItem(String idno, int personVer) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("idno", idno);
        item.put("personVer", personVer);
        return item;
    }

    /** 黑名单密文 → 明文证件号；解密失败返回 null（不让一条坏数据拖垮整次下发）。 */
    private String decryptIdCard(byte[] enc) {
        if (enc == null) {
            return null;
        }
        try {
            String plain = crypto.decrypt(enc);
            return plain == null || plain.isBlank() ? null : plain.trim().toUpperCase();
        } catch (Exception e) {
            log.warn("黑名单证件号解密失败，跳过：{}", e.getMessage());
            return null;
        }
    }

    /**
     * addDevicWhiteInfo / updateDeviceWhiteInfo / delDevicWhiteList：
     * 把队列里待执行的名单变化交给设备，并标记「执行中」。
     */
    public List<Map<String, Object>> claimPersonChanges(Device device, String cmdType) {
        List<PullCommandRepository.Row> rows = commandRepository.listPending(device.getId(), cmdType, MAX_BATCH);
        List<Map<String, Object>> list = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        Set<String> activeIdnos = PullCommandRepository.TYPE_DEL_PERSON.equals(cmdType)
                ? activeIdnos(device) : Set.of();
        for (PullCommandRepository.Row row : rows) {
            String personNo = personNoOf(row.payload());
            if (personNo == null) {
                continue;
            }
            PersonView view = build(personNo, device);
            // 删除指令下发时授权已经撤销，build() 必然返回 null；此时必须回退到档案里查证件号，
            // 否则拿 personNo（如 E000001）当 idno 告诉设备删人，设备找不到这条 → 人删不掉
            String idno = view == null ? idnoOfPerson(personNo) : view.idno();
            // 同一证件号还有生效名单（同一人既是员工又是访客，访客授权到期/被撤）：设备名单按证件号索引，
            // 删了会把在册的员工一起删掉 → 这条删除不下发，直接收掉（黑名单指令按证件号删黑名单，不受此限）
            if (activeIdnos.contains(idno) && !isBlacklistPayload(row.payload())) {
                commandRepository.markDone(List.of(row.id()), 2, "同证件号仍有生效名单，跳过删除");
                log.info("跳过删除名单 device={} personNo={}：同证件号仍有生效名单",
                        device.getDeviceSn(), personNo);
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("idno", idno);
            if (!PullCommandRepository.TYPE_DEL_PERSON.equals(cmdType)) {
                item.put("personVer", view == null ? 1 : view.personVer());
            }
            list.add(item);
            ids.add(row.id());
        }
        if (!ids.isEmpty()) {
            commandRepository.markDispatching(ids, LocalDateTime.now());
            log.info("交付名单变更 device={} type={} 条数={}", device.getDeviceSn(), cmdType, list.size());
        }
        return list;
    }

    /** getDevicWhiteInfo：单个人员详情（含照片 base64）。 */
    public Map<String, Object> personDetail(Device device, String idno) {
        // 黑名单优先：同一个人既被拉黑又有授权时，设备侧必须按黑名单处理
        if (isBlacklisted(idno)) {
            return blackPersonDetail(idno);
        }
        PersonView view = findByIdno(device, idno);
        if (view == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        // 名单类型：员工固定 white；访客用配置项（默认 visitor，但本机固件实测不支持，见 §12.8）
        boolean employee = view.subjectType() == AccessGrant.SUBJECT_EMPLOYEE;
        data.put("usertype", employee ? "white" : props.getDevice().getVisitorUserType());
        data.put("name", view.name());
        data.put("idno", view.idno());
        data.put("peoplestartdate", DATETIME.format(deviceValidFrom(view.validFrom())));
        data.put("peopleenddate", DATETIME.format(deviceValidTo(view.validTo())));
        data.put("timegroupid", 0);
        data.put("group", "访客系统");
        data.put("groupSuffix", employee ? "员工" : "访客");
        // 访客没有照片：passAlgo=true 表示该名单不需要图片
        data.put("passAlgo", view.photoBase64() == null);
        if (view.photoBase64() != null) {
            data.put("picData1", view.photoBase64());
        }
        // 有证件号时顺带回传身份证有效期字段，设备不强制
        return data;
    }

    /** 该证件号是否在生效中的黑名单里。 */
    private boolean isBlacklisted(String idno) {
        if (idno == null || idno.isBlank()) {
            return false;
        }
        String plain = idno.trim().toUpperCase();
        try {
            return blacklistRepository.isBlacklisted(BlacklistRepository.TARGET_ID_CARD,
                    crypto.hmac(plain), LocalDateTime.now());
        } catch (Exception e) {
            log.warn("黑名单判定失败 idno={}：{}", idno, e.getMessage());
            return false;
        }
    }

    /**
     * 黑名单人员详情：设备据此把人放进本地黑名单，刷到就拒绝并回传记录。
     *
     * <p>黑名单不需要照片（{@code passAlgo=true}），有效期给足（永久），
     * 是否仍然生效由平台控制——失效时平台会下发删除指令。
     */
    private Map<String, Object> blackPersonDetail(String idno) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("usertype", "black");
        data.put("name", OpenApiRecordMapper.maskIdCard(idno));
        data.put("idno", idno.trim().toUpperCase());
        data.put("peoplestartdate", DATETIME.format(DEVICE_MIN_VALID_FROM));
        data.put("peopleenddate", DATETIME.format(DEVICE_MAX_VALID_TO));
        data.put("timegroupid", 0);
        data.put("group", "黑名单");
        data.put("groupSuffix", "黑名单");
        data.put("passAlgo", true);
        return data;
    }

    /** syncWhiteResult：设备回报新增/修改/删除结果，按人完成队列指令。 */
    public void syncWhiteResult(Device device, String idno, Integer resultType, Integer resultCode, String msg) {
        int status = resultCode != null && resultCode == 0 ? 2 : 3;
        String cmdType;
        if (resultType == null) {
            cmdType = PullCommandRepository.TYPE_ADD_PERSON;
        } else {
            cmdType = switch (resultType) {
                case 2 -> PullCommandRepository.TYPE_DEL_PERSON;
                case 1 -> PullCommandRepository.TYPE_UPDATE_PERSON;
                default -> PullCommandRepository.TYPE_ADD_PERSON;
            };
        }
        int affected = 0;
        for (String candidate : ackCandidates(device, idno)) {
            affected = commandRepository.markDoneByPerson(device.getId(), cmdType, candidate, status, msg);
            if (affected > 0) {
                break;
            }
        }
        log.info("名单回执 device={} idno={} type={} code={} msg={} 更新队列 {} 条",
                device.getDeviceSn(), idno, resultType, resultCode, msg, affected);
        // 名单变了就回填「人数」：用该门点当前生效授权数作为期望值，
        // 不然设备管理里的人数会一直是登记时的值（真机 1 人却显示 0）
        if (status == 2) {
            deviceRepository.updatePersonCount(device.getId(), activeGrants(device).size());
        }
    }

    /* ---------------- 记录推送 ---------------- */

    /** uploadDetectRecord：记录落库 → 异步传照片 → 触发签到/签离。 */
    public Long receiveRecord(Device device, JsonNode data, String rawJson) {
        String idCard = text(data, "idNum");
        String name = text(data, "name");
        LocalDateTime time = OpenApiRecordMapper.eventTime(text(data, "time"));
        Integer openType = number(data, "openType");
        Integer inout = number(data, "inout");
        // 出口相机可能不上报 inout，回退到设备档案的方向，否则出门记录会被当成进门
        if (inout == null && device.getDirection() != null && device.getDirection() != 2) {
            inout = device.getDirection();
        }
        Integer resultStatus = number(data, "resultStatus");
        String temperature = text(data, "Temp");
        String tableId = text(data, "tableID");
        String id = text(data, "id");

        String personNo = resolvePersonNo(idCard);
        AccessEvent event = OpenApiRecordMapper.toEvent(device.getDeviceSn(), device.getId(),
                device.getGateId(), inout, openType, resultStatus, idCard, name, personNo, time,
                temperature, rawJson);
        // 用 tableID/id 覆盖幂等键，保证设备重推不会重复入库
        AccessEvent withUuid = new AccessEvent(
                OpenApiRecordMapper.eventUuid(tableId, id, device.getDeviceSn(), event.eventTime(), idCard),
                event.deviceId(), event.deviceSn(), event.gateId(), event.direction(),
                event.eventTime(), event.identifyType(), event.personNo(), event.personName(),
                event.idCardMask(), event.resultStatus(), failReasonOf(event, idCard), event.score(),
                event.temperature(), event.mateFlag(), event.abnormalFlag(), event.source(),
                event.rawJson());

        // 二维码：平台核验时已经写过一条（设备点位=真实 SN），设备再回传同一次扫码就合并进去，
        // 否则一次扫码会在通行记录里出现两条（平台一条、设备一条）
        if (event.identifyType() == OpenApiRecordMapper.IDENTIFY_QR) {
            Optional<Long> platformEvent =
                    accessEventRepository.findPlatformQrEvent(device.getDeviceSn(), device.getGateId(),
                            event.eventTime());
            if (platformEvent.isPresent()) {
                String photo = text(data, "scenePhoto");
                if (photo != null && !photo.isBlank()) {
                    captureUploader.uploadAsync(platformEvent.get(), device.getDeviceSn(),
                            withUuid.eventUuid(), photo);
                }
                log.info("二维码记录已合并到平台核验记录 device={} eventId={}",
                        device.getDeviceSn(), platformEvent.get());
                return platformEvent.get();
            }
        }

        Optional<Long> inserted = accessEventRepository.insertIfAbsent(withUuid);        if (inserted.isEmpty()) {
            log.debug("重复记录已忽略 device={} tableID={} id={}", device.getDeviceSn(), tableId, id);
            return null;
        }
        Long eventId = inserted.get();
        String scenePhoto = text(data, "scenePhoto");
        if (scenePhoto != null && !scenePhoto.isBlank()) {
            captureUploader.uploadAsync(eventId, device.getDeviceSn(), withUuid.eventUuid(), scenePhoto);
        }
        visitRecorder.record(withUuid, eventId);
        broadcastService.announcePerson(withUuid);
        log.info("通行记录 device={} idno={} openType={} inout={} result={}",
                device.getDeviceSn(), OpenApiRecordMapper.maskIdCard(idCard), openType, inout, resultStatus);
        return eventId;
    }

    /* ---------------- 二维码 / 密码开门 ---------------- */

    /** 二维码推送：设备把码交给我们判定，返回是否开闸（协议 §3.31）。 */
    public QrTicketService.VerifyResult verifyQr(Device device, String code) {
        // 带上真实 SN 与进/出：通行记录才会落到具体终端，出口终端扫码也才记「出」而不是恒记「进」
        return qrTicketService.verify(code, null, device.getGateId(),
                QrTicketService.ScanSource.device(device.getDeviceSn(), device.getDirection()));
    }

    /* ---------------- 内部工具 ---------------- */

    private List<AccessGrant> activeGrants(Device device) {
        Long gateId = device.getGateId() == null ? 1L : device.getGateId();
        LocalDateTime now = LocalDateTime.now();
        List<AccessGrant> valid = grantRepository.search(null, AccessGrant.STATUS_ACTIVE, 0, 2000).stream()
                .filter(g -> gateId.equals(g.gateId()))
                // 已到期但清理任务（过期 7 天后才清）还没来得及置「已过期」的授权不参与名单/回执匹配
                .filter(g -> g.validTo() == null || !g.validTo().isBefore(now))
                .toList();
        // 同一证件号既是员工又是访客时以员工为准：员工授权排前面，
        // 名单索引 / 详情 / 回执反查先命中的就是员工（2026-12-16）
        List<AccessGrant> ordered = new ArrayList<>(valid.size());
        valid.stream().filter(g -> g.subjectType() == AccessGrant.SUBJECT_EMPLOYEE).forEach(ordered::add);
        valid.stream().filter(g -> g.subjectType() != AccessGrant.SUBJECT_EMPLOYEE).forEach(ordered::add);
        return ordered;
    }

    /** 该设备当前应有的名单证件号集合（生效授权）。 */
    private Set<String> activeIdnos(Device device) {
        Set<String> idnos = new HashSet<>();
        for (AccessGrant grant : activeGrants(device)) {
            PersonView view = build(grant);
            if (view != null && view.idno() != null && !view.idno().isBlank()) {
                idnos.add(view.idno());
            }
        }
        return idnos;
    }

    private PersonView build(String personNo, Device device) {
        for (AccessGrant grant : activeGrants(device)) {
            if (grant.personNo().equals(personNo)) {
                return build(grant);
            }
        }
        return null;
    }

    /**
     * 按 personNo 反查下发用的 idno：有证件号用证件号，没有就用 personNo。
     *
     * <p>刻意不经过 access_grant —— 删除名单时授权已经撤销，按 grant 查不到人。
     */
    private String idnoOfPerson(String personNo) {
        Optional<Employee> employee = employeeRepository.findByPersonNo(personNo);
        if (employee.isPresent()) {
            Employee e = employee.get();
            String idCard = e.getIdCardEnc() == null ? null : crypto.decrypt(e.getIdCardEnc());
            return idCard == null || idCard.isBlank() ? e.getPersonNo() : idCard;
        }
        Optional<Visitor> visitor = visitorRepository.findByPersonNo(personNo);
        if (visitor.isPresent()) {
            Visitor v = visitor.get();
            String idCard = v.getIdCardEnc() == null ? null : crypto.decrypt(v.getIdCardEnc());
            return idCard == null || idCard.isBlank() ? v.getPersonNo() : idCard;
        }
        return personNo;
    }

    /**
     * 设备回执的证件号 → 候选人员编号（按优先级）：员工 > 访客 > 证件号本身。
     *
     * <p>回执只带证件号；同一证件号可能同时挂在员工和访客两套档案下（历史遗留的重叠数据），
     * 员工优先（2026-12-16）：生效授权里员工名下的人排前面，访客排后面；都不在册时按证件号摘要
     * 查员工档案、访客档案；最后把证件号本身作为候选（黑名单指令的 payload 就是证件号）。
     * 停用员工的删除回执走「授权已撤销」，靠员工档案那一层兜住，否则指令会一直卡在「执行中」。
     */
    private List<String> ackCandidates(Device device, String idno) {
        if (idno == null || idno.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        for (AccessGrant grant : activeGrants(device)) {
            PersonView view = build(grant);
            if (view != null && idno.equals(view.idno())) {
                candidates.add(view.personNo());
            }
        }
        String plain = idno.trim();
        for (String value : new String[]{plain, plain.toUpperCase()}) {
            String hmac = crypto.hmac(value);
            employeeRepository.findByIdCardHmac(hmac).ifPresent(e -> candidates.add(e.getPersonNo()));
            visitorRepository.findByIdCardHmac(hmac).ifPresent(v -> candidates.add(v.getPersonNo()));
        }
        candidates.add(idno);
        return List.copyOf(candidates);
    }

    private PersonView findByIdno(Device device, String idno) {
        if (idno == null) {
            return null;
        }
        for (AccessGrant grant : activeGrants(device)) {
            PersonView view = build(grant);
            if (view != null && idno.equals(view.idno())) {
                return view;
            }
        }
        return null;
    }

    private PersonView build(AccessGrant grant) {
        if (grant.subjectType() == AccessGrant.SUBJECT_EMPLOYEE) {
            Optional<Employee> employee = employeeRepository.findById(grant.subjectId());
            if (employee.isEmpty()) {
                return null;
            }
            Employee e = employee.get();
            String idCard = e.getIdCardEnc() == null ? null : crypto.decrypt(e.getIdCardEnc());
            // 员工没有身份证时用品编号当唯一标识（协议只要求 idno 不重复）
            String idno = idCard == null || idCard.isBlank() ? e.getPersonNo() : idCard;
            return new PersonView(grant.personNo(), idno, e.getName(), grant.validFrom(), grant.validTo(),
                    grant.subjectType(), personVer(grant), facePhoto(e.getId()));
        }
        Optional<Visitor> visitor = visitorRepository.findById(grant.subjectId());
        if (visitor.isEmpty()) {
            return null;
        }
        Visitor v = visitor.get();
        String idCard = v.getIdCardEnc() == null ? null : crypto.decrypt(v.getIdCardEnc());
        String idno = idCard == null || idCard.isBlank() ? v.getPersonNo() : idCard;
        return new PersonView(grant.personNo(), idno, v.getName(), grant.validFrom(), grant.validTo(),
                grant.subjectType(), personVer(grant), visitorPhoto(v));
    }

    /**
     * 访客照片：<b>永远不下发</b>。
     *
     * <p>业务要求访客必须刷身份证进门、不允许刷脸，所以这里固定返回 null，
     * 让 {@code passAlgo=true}——设备只按证件号建名单，不做人脸比对。
     * 即使数据库里残留了历史照片（旧版本访客自助采集的），也不会再推到设备。
     */
    private String visitorPhoto(Visitor v) {
        return null;
    }

    /** 员工人脸照片 → base64（优先压缩件）；失败返回 null 由 passAlgo 兜底。 */
    private String facePhoto(Long employeeId) {
        if (employeeId == null || !storageService.configured()) {
            return null;
        }
        try {
            return faceRepository.findCurrent(employeeId)
                    .map(face -> {
                        String key = face.ossKeyStd() != null && !face.ossKeyStd().isBlank()
                                ? face.ossKeyStd() : face.ossKey();
                        return key == null ? null : Base64.getEncoder().encodeToString(storageService.getObject(key));
                    })
                    .orElse(null);
        } catch (Exception e) {
            log.warn("读取员工 {} 照片失败，本次按无照片下发：{}", employeeId, e.getMessage());
            return null;
        }
    }

    /**
     * 设备回传的证件号 → 平台人员编号。
     *
     * <p>必须员工优先：之前只查访客表，导致员工刷脸/刷证的记录 person_no 全为空，
     * 「通行记录」按人汇总（traffic/summary 要求 person_no 非空）就一条都查不出来。
     * 证件号大小写规范化规则员工和访客不一定一致，两种都试一次。
     */
    /**
     * 失败记录的拒绝原因：设备只会报「未通过」，平台知道真实原因时补上，通行记录才看得懂。
     *
     * <p>黑名单拦截时设备同样只回 {@code resultStatus=0}，所以这里按证件号回查一次黑名单。
     */
    private String failReasonOf(AccessEvent event, String idCard) {
        if (event.resultStatus() == 1 || idCard == null || idCard.isBlank()) {
            return event.failReason();
        }
        try {
            if (blacklistRepository.isBlacklisted(BlacklistRepository.TARGET_ID_CARD,
                    crypto.hmac(idCard.trim()), LocalDateTime.now())) {
                return "黑名单拦截";
            }
        } catch (Exception e) {
            log.debug("黑名单回查失败 idno={}：{}", OpenApiRecordMapper.maskIdCard(idCard), e.getMessage());
        }
        return event.failReason();
    }

    private String resolvePersonNo(String idCard) {
        if (idCard == null || idCard.isBlank()) {
            return null;
        }
        String raw = idCard.trim();
        for (String candidate : new String[]{raw, raw.toUpperCase()}) {
            String hmac = crypto.hmac(candidate);
            Optional<Employee> employee = employeeRepository.findByIdCardHmac(hmac);
            if (employee.isPresent()) {
                return employee.get().getPersonNo();
            }
            Optional<Visitor> visitor = visitorRepository.findByIdCardHmac(hmac);
            if (visitor.isPresent()) {
                return visitor.get().getPersonNo();
            }
        }
        return null;
    }

    private String personNoOf(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode node = JSON.readTree(payload);
            JsonNode personNo = node.get("personNo");
            return personNo == null || personNo.isNull() ? null : personNo.asText();
        } catch (Exception e) {
            return null;
        }
    }

    /** 黑名单指令的 payload 带 {@code usertype=black}，personNo 存的是证件号。 */
    private boolean isBlacklistPayload(String payload) {
        if (payload == null || payload.isBlank()) {
            return false;
        }
        try {
            return "black".equals(JSON.readTree(payload).path("usertype").asText(null));
        } catch (Exception e) {
            return false;
        }
    }

    private String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private Integer number(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.asInt();
        }
        try {
            return Integer.parseInt(value.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 名单视图（内部使用）。 */
    public record PersonView(String personNo, String idno, String name,
                             LocalDateTime validFrom, LocalDateTime validTo,
                             int subjectType, int personVer, String photoBase64) {
    }

    /**
     * 下发给设备的有效期上限。
     *
     * <p>平台内部用 {@code 9999-12-31} 表示"永久有效"，但设备端按 32 位时间戳换算有效期，
     * 9999 年会被截断成负数，机器上直接显示"已过期"（2026-11-20 真机实测踩到）。
     * 统一切到 2037-12-31（仍在 32 位有符号时间戳范围内），对业务等同于永久。
     */
    static final LocalDateTime DEVICE_MAX_VALID_TO = LocalDateTime.of(2037, 12, 31, 23, 59, 59);

    /**
     * 名单版本号基数。
     *
     * <p>设备用 {@code personVer} 判断"这个人要不要重新拉详情"，值没变就跳过。
     * 下发口径变化时（例如名单类型从统一 white 改成访客 visitor）递增这个基数，
     * 强制设备刷新一遍，否则设备会认为名单没变化、继续用旧类型。
     *
     * <p>2026-12-16：员工/访客同证件号重叠期间，设备上部分人的详情是按访客取的有效期（已过期），
     * 基数 1000 → 1001 让这些人在下次同步时强制重拉员工详情。
     */
    private static final int PERSON_VER_BASE = 1001;

    private int personVer(AccessGrant grant) {
        Long id = grant.id();
        return PERSON_VER_BASE + (id == null ? 0 : id.intValue());
    }

    /** 起始日期为空按"很久以前"下发，避免设备把空值当成"未生效"。 */
    private static final LocalDateTime DEVICE_MIN_VALID_FROM = LocalDateTime.of(2000, 1, 1, 0, 0);

    private static LocalDateTime deviceValidFrom(LocalDateTime from) {
        return from == null ? DEVICE_MIN_VALID_FROM : from;
    }

    /** 结束日期为空或超过上限时统一截断，原因见 {@link #DEVICE_MAX_VALID_TO}。 */
    static LocalDateTime deviceValidTo(LocalDateTime to) {
        return to == null || to.isAfter(DEVICE_MAX_VALID_TO) ? DEVICE_MAX_VALID_TO : to;
    }

    /** 供控制器判断是否需要补 mac/型号。 */
    public boolean isPlaceholderMac(Device device) {
        return device.getMac() != null && device.getMac().startsWith("PULL-");
    }

    /** 设备已主动拉取某类指令（如参数/时间），把队列里该类指令直接置成功。 */
    public int completeSimpleCommand(Long deviceId, String cmdType, String message) {
        List<Long> ids = new ArrayList<>();
        for (PullCommandRepository.Row row : commandRepository.listPending(deviceId, cmdType, MAX_BATCH)) {
            ids.add(row.id());
        }
        for (PullCommandRepository.Row row : commandRepository.listDispatching(deviceId, cmdType, MAX_BATCH)) {
            ids.add(row.id());
        }
        if (ids.isEmpty()) {
            return 0;
        }
        commandRepository.markDispatching(ids, LocalDateTime.now());
        commandRepository.markDone(ids, 2, message);
        return ids.size();
    }

    /** 设备上报 mac 时补齐档案。 */
    public void bindMac(Device device, String mac) {        if (mac == null || mac.isBlank() || !isPlaceholderMac(device)) {
            return;
        }
        try {
            deviceRepository.bindMac(device.getId(), mac.trim());
            log.info("为设备 {} 绑定真实 mac={}", device.getDeviceSn(), mac);
        } catch (Exception e) {
            log.warn("绑定 mac 失败 device={} mac={}：{}", device.getDeviceSn(), mac, e.getMessage());
        }
    }
}
