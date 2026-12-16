package com.fangke.visitor.device.pull;

import com.fangke.visitor.appointment.model.Visitor;
import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.config.AppProperties;
import com.fangke.visitor.device.model.Device;
import com.fangke.visitor.device.service.AccessEventRepository;
import com.fangke.visitor.device.service.CaptureUploader;
import com.fangke.visitor.device.service.DeviceRepository;
import com.fangke.visitor.device.service.VisitRecorder;
import com.fangke.visitor.dispatch.model.AccessGrant;
import com.fangke.visitor.dispatch.repository.AccessGrantRepository;
import com.fangke.visitor.employee.model.Employee;
import com.fangke.visitor.employee.repository.EmployeeFaceRepository;import com.fangke.visitor.employee.repository.EmployeeRepository;
import com.fangke.visitor.gate.repository.InMemoryGateRepository;
import com.fangke.visitor.gate.service.GateService;
import com.fangke.visitor.qr.service.QrTicketService;
import com.fangke.visitor.security.CryptoService;
import com.fangke.visitor.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 轮询式终端：心跳指令选择、自动登记、名单详情。
 *
 * <p>重点锁"平台不能主动推"这一约束下的行为：所有下发都必须经过 device_cmd 队列，
 * 且远程开门下发给设备后要立即出队（否则超时重排会反复开门）。
 */
class OpenApiDeviceServiceTest {

    private FakeCmdRepo cmdRepo;
    private DeviceRepository deviceRepo;
    private AccessGrantRepository grantRepo;
    private VisitorRepository visitorRepo;
    private AccessEventRepository eventRepo;
    private com.fangke.visitor.employee.repository.EmployeeRepository employeeRepo;
    private com.fangke.visitor.appointment.repository.BlacklistRepository blacklistRepo;
    private CryptoService crypto;
    private OpenApiDeviceService service;
    private GateService gateService;
    private AppProperties props;

    @BeforeEach
    void setUp() {
        props = new AppProperties();
        props.getCrypto().setAesKey("unit-aes");
        props.getCrypto().setHmacKey("unit-hmac");
        props.getDevice().setPullHeartSeconds(30);
        props.getDevice().setPullCommandTimeoutSeconds(300);
        props.getDevice().setMaxRetry(3);
        crypto = new CryptoService(props);

        cmdRepo = new FakeCmdRepo();
        deviceRepo = mock(DeviceRepository.class);
        grantRepo = mock(AccessGrantRepository.class);
        visitorRepo = mock(VisitorRepository.class);
        eventRepo = mock(AccessEventRepository.class);
        employeeRepo = mock(com.fangke.visitor.employee.repository.EmployeeRepository.class);
        blacklistRepo = mock(com.fangke.visitor.appointment.repository.BlacklistRepository.class);

        gateService = new GateService(InMemoryGateRepository.withUnassigned(), props);
        service = new OpenApiDeviceService(deviceRepo, cmdRepo, grantRepo, visitorRepo,
                blacklistRepo,
                mock(com.fangke.visitor.admin.repository.AdminBlacklistRepository.class),
                employeeRepo, mock(EmployeeFaceRepository.class),
                mock(StorageService.class), crypto, eventRepo,
                mock(VisitRecorder.class), mock(CaptureUploader.class),
                mock(QrTicketService.class), gateService,
                mock(com.fangke.visitor.broadcast.BroadcastService.class), props);
    }

    private Device device() {
        Device d = new Device();
        d.setId(1L);
        d.setDeviceSn("NEW-SN-001");
        d.setDeviceName("新终端");
        d.setGateId(1L);
        d.setDirection(1);
        d.setChannel(Device.Channel.PULL);
        d.setStatus(1);
        return d;
    }

    @Test
    @DisplayName("无指令：action 返回字符串 null（协议要求），并带心跳间隔")
    void idleHeartbeat() {
        Map<String, Object> data = service.heartbeat(device());

        assertEquals("null", data.get("action"));
        assertEquals(30, data.get("heartTime"));
        assertNull(data.get("actionPara"));
    }

    @Test
    @DisplayName("有待下发名单：心跳只回 action，不抢先置执行中；设备来取名单时才置执行中")
    void addPersonAction() {
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_ADD_PERSON, 5, "{\"personNo\":\"V1\"}", null);

        Map<String, Object> data = service.heartbeat(device());

        assertEquals("addDevicWhiteInfo", data.get("action"));
        assertFalse(cmdRepo.rows.get(0).dispatched(),
                "心跳不能抢先领取名单指令，否则设备随后取名单会拿到空列表");

        List<Map<String, Object>> list = service.claimPersonChanges(device(), PullCommandRepository.TYPE_ADD_PERSON);

        assertEquals(1, list.size());
        assertEquals("V1", list.get(0).get("idno"));
        assertTrue(cmdRepo.rows.get(0).dispatched(), "设备真正取名单时才进入执行中");
    }

    @Test
    @DisplayName("删除名单：授权已撤销也要按证件号告诉设备删谁")
    void deleteUsesIdCardAfterRevoke() {
        Employee employee = new Employee();
        employee.setId(9L);
        employee.setEmpNo("JS001");
        employee.setPersonNo("E000001");
        employee.setName("张三");
        employee.setIdCardEnc(crypto.encrypt("342221199704020012"));

        EmployeeRepository employeeRepo = mock(EmployeeRepository.class);
        when(employeeRepo.findByPersonNo("E000001")).thenReturn(Optional.of(employee));
        OpenApiDeviceService svc = new OpenApiDeviceService(deviceRepo, cmdRepo, grantRepo, visitorRepo,
                mock(com.fangke.visitor.appointment.repository.BlacklistRepository.class),
                mock(com.fangke.visitor.admin.repository.AdminBlacklistRepository.class),
                employeeRepo, mock(EmployeeFaceRepository.class), mock(StorageService.class), crypto,
                mock(AccessEventRepository.class), mock(VisitRecorder.class), mock(CaptureUploader.class),
                mock(QrTicketService.class), gateService,
                mock(com.fangke.visitor.broadcast.BroadcastService.class), props);

        // 停用后该员工没有任何生效授权，build(personNo, device) 会返回 null
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_DEL_PERSON, 5, "{\"personNo\":\"E000001\"}", null);

        List<Map<String, Object>> list = svc.claimPersonChanges(device(), PullCommandRepository.TYPE_DEL_PERSON);

        assertEquals(1, list.size());
        assertEquals("342221199704020012", list.get(0).get("idno"),
                "授权已撤销，必须走证件号删人；用品编号设备找不到这条名单");
    }

    @Test
    @DisplayName("优先级：远程开门 > 校时 > 参数 > 名单")
    void actionPriority() {
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_ADD_PERSON, 5, "{\"personNo\":\"V1\"}", null);
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_SYNC_TIME, 8, null, null);
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_OPEN_DOOR, 10, null, null);

        assertEquals("setDeviceRemoteOpen", service.heartbeat(device()).get("action"));
        // 开门下发后立即出队：不能因为没回执而重放
        assertTrue(cmdRepo.rows.stream()
                .filter(r -> PullCommandRepository.TYPE_OPEN_DOOR.equals(r.cmdType))
                .allMatch(r -> r.status() == 2));

        assertEquals("syncDeviceTime", service.heartbeat(device()).get("action"));
        assertEquals("addDevicWhiteInfo", service.heartbeat(device()).get("action"));
    }

    @Test
    @DisplayName("心跳会先回收超时未回执的指令")
    void heartbeatRequeuesStale() {
        service.heartbeat(device());
        assertTrue(cmdRepo.requeued);
    }

    @Test
    @DisplayName("首次出现自动登记（channel=PULL），已存在则直接返回")
    void resolveOrRegister() {
        when(deviceRepo.findBySn("NEW-SN-001")).thenReturn(Optional.empty());
        when(deviceRepo.register(any(Device.class))).thenReturn(9L);

        Device created = service.resolveOrRegister("NEW-SN-001", "192.168.10.60");
        assertEquals(9L, created.getId());
        assertEquals(Device.Channel.PULL, created.getChannel());
        assertEquals("PULL-NEW-SN-001", created.getMac(), "mac 先占位，等设备上报真实值");
        assertEquals(gateService.unassignedGateId(), created.getGateId(),
                "新设备先放「待分配」门点，不能默认落到 1 号门");

        when(deviceRepo.findBySn("OLD")).thenReturn(Optional.of(device()));
        assertEquals("NEW-SN-001", service.resolveOrRegister("OLD", null).getDeviceSn());
    }

    @Test
    @DisplayName("名单索引：只返回该门点的生效授权，idno 用证件号、没有则用品编号")
    void personIndex() {
        AccessGrant grant = grant(1L, 2, 5L, "V000001");
        when(grantRepo.search(null, AccessGrant.STATUS_ACTIVE, 0, 2000)).thenReturn(List.of(grant));
        Visitor visitor = new Visitor();
        visitor.setId(5L);
        visitor.setPersonNo("V000001");
        visitor.setName("张三");
        visitor.setIdCardEnc(crypto.encrypt("110101199003070011"));
        when(visitorRepo.findById(5L)).thenReturn(Optional.of(visitor));

        List<Map<String, Object>> index = service.personIndex(device());

        assertEquals(1, index.size());
        assertEquals("110101199003070011", index.get(0).get("idno"));
        // personVer = PERSON_VER_BASE(1001) + 授权 id，基数用于下发口径变化时强制设备刷新
        assertEquals(1002, index.get(0).get("personVer"));
    }

    @Test
    @DisplayName("名单详情：访客无照片时 passAlgo=true（协议要求不带图也能下发）")
    void personDetailWithoutPhoto() {
        AccessGrant grant = grant(1L, 2, 5L, "V000001");
        when(grantRepo.search(null, AccessGrant.STATUS_ACTIVE, 0, 2000)).thenReturn(List.of(grant));
        Visitor visitor = new Visitor();
        visitor.setId(5L);
        visitor.setPersonNo("V000001");
        visitor.setName("张三");
        visitor.setIdCardEnc(crypto.encrypt("110101199003070011"));
        when(visitorRepo.findById(5L)).thenReturn(Optional.of(visitor));

        Map<String, Object> detail = service.personDetail(device(), "110101199003070011");

        assertEquals("white", detail.get("usertype"),
                "本机固件不支持 visitor 类型，访客仍按 white 下发（见 application.yml 注释）");
        assertEquals("张三", detail.get("name"));
        assertEquals(true, detail.get("passAlgo"));
        assertTrue(String.valueOf(detail.get("peoplestartdate")).startsWith("2026-11-19"));
        assertNull(service.personDetail(device(), "NOT-EXIST"));
    }

    @Test
    @DisplayName("名单回执：按 idno 反查 personNo 后完成对应指令")
    void syncWhiteResultCompletesCommand() {
        AccessGrant grant = grant(1L, 2, 5L, "V000001");
        when(grantRepo.search(null, AccessGrant.STATUS_ACTIVE, 0, 2000)).thenReturn(List.of(grant));
        Visitor visitor = new Visitor();
        visitor.setId(5L);
        visitor.setPersonNo("V000001");
        visitor.setName("张三");
        visitor.setIdCardEnc(crypto.encrypt("110101199003070011"));
        when(visitorRepo.findById(5L)).thenReturn(Optional.of(visitor));
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_ADD_PERSON, 5, "{\"personNo\":\"V000001\"}", null);

        service.syncWhiteResult(device(), "110101199003070011", 0, 0, "ok");

        assertEquals(2, cmdRepo.rows.get(0).status());
    }

    /* ---------------- 员工/访客同证件号重叠（2026-12-16） ---------------- */

    private static final String OVERLAP_IDNO = "230106197404011434";

    private Employee stubEmployee(Long id, String personNo, String name) {
        Employee e = new Employee();
        e.setId(id);
        e.setPersonNo(personNo);
        e.setName(name);
        e.setIdCardEnc(crypto.encrypt(OVERLAP_IDNO));
        return e;
    }

    private Visitor stubVisitor(Long id, String personNo, String name) {
        Visitor v = new Visitor();
        v.setId(id);
        v.setPersonNo(personNo);
        v.setName(name);
        v.setIdCardEnc(crypto.encrypt(OVERLAP_IDNO));
        return v;
    }

    /** 员工授权 33（id 小）与访客授权 187（id 大）同证件号：历史数据里按 id 倒序会先命中访客。 */
    private void stubOverlap() {
        AccessGrant employeeGrant = grant(33L, AccessGrant.SUBJECT_EMPLOYEE, 90L, "E000008");
        AccessGrant visitorGrant = grant(187L, AccessGrant.SUBJECT_VISITOR, 65L, "V202612150001");
        when(grantRepo.search(null, AccessGrant.STATUS_ACTIVE, 0, 2000))
                .thenReturn(List.of(visitorGrant, employeeGrant));
        Employee employee = stubEmployee(90L, "E000008", "王越雷");
        Visitor visitor = stubVisitor(65L, "V202612150001", "王越雷(访客)");
        when(employeeRepo.findById(90L)).thenReturn(Optional.of(employee));
        when(employeeRepo.findByPersonNo("E000008")).thenReturn(Optional.of(employee));
        when(employeeRepo.findByIdCardHmac(anyString())).thenReturn(Optional.of(employee));
        when(visitorRepo.findById(65L)).thenReturn(Optional.of(visitor));
        when(visitorRepo.findByPersonNo("V202612150001")).thenReturn(Optional.of(visitor));
        when(visitorRepo.findByIdCardHmac(anyString())).thenReturn(Optional.of(visitor));
    }

    @Test
    @DisplayName("员工与访客同证件号：名单索引/详情/回执一律以员工为准")
    void employeeWinsOverVisitor() {
        stubOverlap();

        List<Map<String, Object>> index = service.personIndex(device());
        assertEquals(1, index.size(), "同一证件号在名单索引里只出现一次");
        assertEquals(1034, index.get(0).get("personVer"), "员工授权排前：personVer 取员工那条（1001 + 33）");

        Map<String, Object> detail = service.personDetail(device(), OVERLAP_IDNO);
        assertEquals("员工", detail.get("groupSuffix"), "详情要按员工下发，不能按访客");

        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_ADD_PERSON, 5, "{\"personNo\":\"E000008\"}", null);
        service.syncWhiteResult(device(), OVERLAP_IDNO, 0, 0, "添加成功");
        assertEquals(2, cmdRepo.rows.get(0).status(), "回执要收掉员工名下的那条指令");
    }

    @Test
    @DisplayName("回执候选兜底：员工在册时，访客名下的待办也能被同一次回执收掉")
    void ackFallsBackToVisitorCandidate() {
        stubOverlap();
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_DEL_PERSON, 5, "{\"personNo\":\"V202612150001\"}", null);

        service.syncWhiteResult(device(), OVERLAP_IDNO, 2, 0, "");

        assertEquals(2, cmdRepo.rows.get(0).status(), "不能因为反查成员工编号就匹配不到访客指令、卡到超时");
    }

    @Test
    @DisplayName("访客授权已过期（还没到 7 天清理期）时不参与匹配，以员工授权为准")
    void expiredVisitorGrantIgnored() {
        AccessGrant employeeGrant = grant(33L, AccessGrant.SUBJECT_EMPLOYEE, 90L, "E000008");
        AccessGrant expiredVisitorGrant = new AccessGrant(187L, AccessGrant.SUBJECT_VISITOR, 65L,
                "V202612150001", 87L, 1L, LocalDateTime.now().minusDays(3),
                LocalDateTime.now().minusDays(1), AccessGrant.STATUS_ACTIVE);
        when(grantRepo.search(null, AccessGrant.STATUS_ACTIVE, 0, 2000))
                .thenReturn(List.of(expiredVisitorGrant, employeeGrant));
        when(employeeRepo.findById(90L)).thenReturn(Optional.of(stubEmployee(90L, "E000008", "王越雷")));

        List<Map<String, Object>> index = service.personIndex(device());
        assertEquals(1, index.size(), "只剩员工那条");
        assertEquals(1034, index.get(0).get("personVer"));
    }

    @Test
    @DisplayName("删除名单：同证件号还有员工生效授权时不删设备，避免把在册员工一起删掉")
    void deleteSkippedWhenSameIdnoStillActive() {
        stubOverlap();
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_DEL_PERSON, 5, "{\"personNo\":\"V202612150001\"}", null);

        List<Map<String, Object>> list = service.claimPersonChanges(device(), PullCommandRepository.TYPE_DEL_PERSON);

        assertTrue(list.isEmpty(), "同证件号仍有生效名单：不能下发删除");
        assertEquals(2, cmdRepo.rows.get(0).status(), "指令直接收掉，不能留着反复重试");
    }

    @Test
    @DisplayName("黑名单名单删除不受「同证件号仍有生效名单」限制")
    void blacklistDeleteStillDelivered() {
        stubOverlap();
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_DEL_PERSON, 5,
                "{\"personNo\":\"" + OVERLAP_IDNO + "\",\"idno\":\"" + OVERLAP_IDNO + "\",\"usertype\":\"black\"}", null);

        List<Map<String, Object>> list = service.claimPersonChanges(device(), PullCommandRepository.TYPE_DEL_PERSON);

        assertEquals(1, list.size(), "黑名单删除要照常下发");
        assertEquals(OVERLAP_IDNO, list.get(0).get("idno"));
    }

    @Test
    @DisplayName("二维码记录：设备回传的扫码记录合并到平台核验记录，不重复入库")
    void mergeDeviceQrRecordIntoPlatformEvent() throws Exception {
        when(eventRepo.findPlatformQrEvent(any(), any(), any())).thenReturn(Optional.of(99L));
        var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"time\":\"2026-11-21 16:32:49\",\"openType\":5,\"inout\":1,\"resultStatus\":1}");

        Long eventId = service.receiveRecord(device(), node, node.toString());

        assertEquals(99L, eventId, "同一门点 60 秒内的二维码扫码应合并到平台那条记录");
        verify(eventRepo, org.mockito.Mockito.never()).insertIfAbsent(any());
    }

    @Test
    @DisplayName("参数下发：设备回调后把「执行中」的指令收掉，不再卡到超时重试")
    void paramSyncCompletesAfterDevicePull() {
        cmdRepo.enqueue(1L, PullCommandRepository.TYPE_PARAM_SYNC, 7, null, null);

        Map<String, Object> data = service.heartbeat(device());
        assertEquals("syncDeviceParameter", data.get("action"));
        assertEquals(1, cmdRepo.rows.get(0).status(), "心跳交付后是执行中");

        int done = service.completeSimpleCommand(1L, PullCommandRepository.TYPE_PARAM_SYNC, "设备已拉取参数");

        assertEquals(1, done);
        assertEquals(2, cmdRepo.rows.get(0).status(), "回调后必须收掉，否则会一直卡到超时报废");
    }

    @Test
    @DisplayName("通行记录：黑名单拦截的失败记录，原因补成「黑名单拦截」")
    void blacklistFailureReason() throws Exception {
        when(blacklistRepo.isBlacklisted(anyInt(), anyString(), any())).thenReturn(true);
        when(employeeRepo.findByIdCardHmac(anyString())).thenReturn(Optional.empty());
        when(visitorRepo.findByIdCardHmac(anyString())).thenReturn(Optional.empty());
        var captor = org.mockito.ArgumentCaptor.forClass(
                com.fangke.visitor.device.model.AccessEvent.class);
        when(eventRepo.insertIfAbsent(captor.capture())).thenReturn(Optional.of(7L));
        var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"time\":\"2026-11-21 17:02:41\",\"openType\":2,\"inout\":1,\"resultStatus\":0,"
                        + "\"idNum\":\"342221199704020012\"}");

        service.receiveRecord(device(), node, node.toString());

        assertEquals("黑名单拦截", captor.getValue().failReason());
    }

    @Test
    @DisplayName("出口相机：记录没带 inout 时按设备方向（0 出口）落库")
    void recordDirectionFallsBackToDevice() throws Exception {
        var captor = org.mockito.ArgumentCaptor.forClass(com.fangke.visitor.device.model.AccessEvent.class);
        when(eventRepo.insertIfAbsent(captor.capture())).thenReturn(Optional.of(11L));
        Device exit = device();
        exit.setDirection(0);
        var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"time\":\"2026-11-21 18:00:00\",\"openType\":2,\"resultStatus\":1,"
                        + "\"idNum\":\"342221199704020012\"}");

        service.receiveRecord(exit, node, node.toString());

        assertEquals(0, captor.getValue().direction(), "出口相机不能把出门记录记成进门");
    }

    private AccessGrant grant(Long id, int subjectType, Long subjectId, String personNo) {
        return new AccessGrant(id, subjectType, subjectId, personNo, 100L, 1L,
                LocalDateTime.of(2026, 11, 19, 0, 0), LocalDateTime.of(2037, 1, 1, 0, 0),
                AccessGrant.STATUS_ACTIVE);
    }

    /* ---------------- 内存指令队列 ---------------- */

    static class FakeCmdRepo implements PullCommandRepository {

        record RowState(Long id, Long deviceId, String cmdType, int priority, String payload,
                        int status, LocalDateTime startedAt) {
            boolean dispatched() {
                return status == 1;
            }
        }

        final List<RowState> rows = new ArrayList<>();
        boolean requeued = false;
        private long seq = 0;

        @Override
        public long enqueue(Long deviceId, String cmdType, int priority, String payload, Long batchId) {
            long id = ++seq;
            rows.add(new RowState(id, deviceId, cmdType, priority, payload, 0, null));
            return id;
        }

        @Override
        public List<Row> listPending(Long deviceId, String cmdType, int limit) {
            return rows.stream()
                    .filter(r -> r.deviceId().equals(deviceId) && r.cmdType().equals(cmdType) && r.status() == 0)
                    .limit(limit)
                    .map(r -> new Row(r.id(), r.cmdType(), r.priority(), r.payload(), 0))
                    .toList();
        }

        @Override
        public boolean hasPending(Long deviceId, String cmdType) {
            return rows.stream().anyMatch(r -> r.deviceId().equals(deviceId)
                    && r.cmdType().equals(cmdType) && r.status() == 0);
        }

        @Override
        public List<Row> listDispatching(Long deviceId, String cmdType, int limit) {
            return rows.stream()
                    .filter(r -> r.deviceId().equals(deviceId) && r.cmdType().equals(cmdType) && r.status() == 1)
                    .limit(limit)
                    .map(r -> new Row(r.id(), r.cmdType(), r.priority(), r.payload(), r.status()))
                    .toList();
        }

        @Override
        public void markDispatching(List<Long> ids, LocalDateTime at) {
            for (Long id : ids) {
                replaceStatus(id, 1);
            }
        }

        @Override
        public void markDone(List<Long> ids, int status, String errorMsg) {
            for (Long id : ids) {
                replaceStatus(id, status);
            }
        }

        @Override
        public int markDoneByPerson(Long deviceId, String cmdType, String personNo, int status, String message) {
            int affected = 0;
            for (int i = 0; i < rows.size(); i++) {
                RowState r = rows.get(i);
                if (r.deviceId().equals(deviceId) && r.cmdType().equals(cmdType)
                        && r.status() != 2 && (r.payload() == null || r.payload().contains(personNo))) {
                    rows.set(i, new RowState(r.id(), r.deviceId(), r.cmdType(), r.priority(), r.payload(),
                            status, r.startedAt()));
                    affected++;
                }
            }
            return affected;
        }

        @Override
        public int requeueStale(Long deviceId, LocalDateTime dispatchedBefore, int maxRetry) {
            requeued = true;
            return 0;
        }

        @Override
        public long countPending(Long deviceId) {
            return rows.stream().filter(r -> r.deviceId().equals(deviceId) && r.status() < 2).count();
        }

        @Override
        public Optional<Row> findById(Long id) {
            return rows.stream().filter(r -> r.id().equals(id))
                    .map(r -> new Row(r.id(), r.cmdType(), r.priority(), r.payload(), 0)).findFirst();
        }

        private void replaceStatus(Long id, int status) {
            for (int i = 0; i < rows.size(); i++) {
                RowState r = rows.get(i);
                if (r.id().equals(id)) {
                    rows.set(i, new RowState(r.id(), r.deviceId(), r.cmdType(), r.priority(), r.payload(),
                            status, LocalDateTime.now()));
                }
            }
        }
    }
}
