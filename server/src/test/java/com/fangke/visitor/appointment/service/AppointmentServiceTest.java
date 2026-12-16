package com.fangke.visitor.appointment.service;

import com.fangke.visitor.appointment.dto.AppointmentCreateRequest;
import com.fangke.visitor.appointment.dto.AppointmentView;
import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.model.AppointmentMate;
import com.fangke.visitor.appointment.model.Visitor;
import com.fangke.visitor.appointment.repository.AppointmentRepository;
import com.fangke.visitor.appointment.repository.BlacklistRepository;
import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.config.AppProperties;
import com.fangke.visitor.gate.repository.InMemoryGateRepository;
import com.fangke.visitor.gate.service.GateService;
import com.fangke.visitor.appointment.repository.InMemoryAppointmentGateRepository;
import com.fangke.visitor.security.CryptoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppointmentServiceTest {

    private static final String VISITOR_ID = "110101199003074477";
    private static final String VISIT_PHONE = "13800138000";

    /* ---------------- 测试替身 ---------------- */

    static class InMemoryVisitorRepository implements VisitorRepository {
        final Map<Long, Visitor> store = new LinkedHashMap<>();
        final List<String> consents = new ArrayList<>();
        /** visitorId → 档案主微信（首次绑定后不抢占，2026-12-16） */
        final Map<Long, String> mainOpenid = new LinkedHashMap<>();
        final AtomicLong seq = new AtomicLong();

        @Override
        public Optional<Visitor> findById(Long id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public Optional<Visitor> findByIdCardHmac(String hmac) {
            return store.values().stream().filter(v -> hmac.equals(v.getIdCardHmac())).findFirst();
        }

        @Override
        public Optional<Visitor> findByPhoneHmac(String phoneHmac) {
            return store.values().stream().filter(v -> phoneHmac.equals(v.getPhoneHmac())).findFirst();
        }

        @Override
        public long insert(Visitor v) {
            long id = seq.incrementAndGet();
            v.setId(id);
            store.put(id, v);
            return id;
        }

        @Override
        public void update(Visitor v) {
            store.put(v.getId(), v);
        }

        @Override
        public Optional<Visitor> findByWxOpenid(String wxOpenid) {
            return mainOpenid.entrySet().stream()
                    .filter(e -> e.getValue().equals(wxOpenid))
                    .map(e -> store.get(e.getKey()))
                    .filter(java.util.Objects::nonNull)
                    .findFirst();
        }

        @Override
        public void bindWxOpenid(Long visitorId, String wxOpenid) {
            mainOpenid.values().removeIf(wxOpenid::equals);
            mainOpenid.put(visitorId, wxOpenid);
        }

        @Override
        public void bindWxOpenidIfAbsent(Long visitorId, String wxOpenid) {
            boolean openidTaken = mainOpenid.entrySet().stream()
                    .anyMatch(e -> e.getValue().equals(wxOpenid) && !e.getKey().equals(visitorId));
            if (!openidTaken && !mainOpenid.containsKey(visitorId)) {
                mainOpenid.put(visitorId, wxOpenid);
            }
        }

        @Override
        public void updateFace(Long visitorId, String ossKey, int status) {
        }
        @Override
        public void recordConsent(Long visitorId, int consentType, String version, String ip, String ua) {
            consents.add(visitorId + ":" + consentType + ":" + version);
        }

        @Override
        public Optional<String> findMaxPersonNoByPrefix(String prefix) {
            return store.values().stream().map(Visitor::getPersonNo)
                    .filter(p -> p.startsWith(prefix)).max(String::compareTo);
        }
    }

    static class InMemoryAppointmentRepository implements AppointmentRepository {
        final Map<Long, Appointment> store = new LinkedHashMap<>();
        final List<AppointmentMate> mates = new ArrayList<>();
        final AtomicLong seq = new AtomicLong();

        @Override
        public long insert(Appointment a) {
            long id = seq.incrementAndGet();
            a.setId(id);
            a.setCreatedAt(LocalDateTime.now());
            store.put(id, a);
            return id;
        }

        @Override
        public void update(Appointment a) {
            store.put(a.getId(), a);
        }

        @Override
        public void updateStatus(Long id, int status) {
            store.get(id).setStatus(status);
        }

        @Override
        public Optional<Appointment> findByNo(String appointmentNo) {
            return store.values().stream().filter(a -> a.getAppointmentNo().equals(appointmentNo)).findFirst();
        }

        @Override
        public Optional<Appointment> findById(Long id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public List<Appointment> findByVisitor(Long visitorId, Integer status, int offset, int limit) {
            return store.values().stream()
                    .filter(a -> a.getVisitorId().equals(visitorId))
                    .filter(a -> status == null || a.getStatus() == status)
                    .skip(offset).limit(limit).toList();
        }

        @Override
        public long countByVisitor(Long visitorId, Integer status) {
            return store.values().stream()
                    .filter(a -> a.getVisitorId().equals(visitorId))
                    .filter(a -> status == null || a.getStatus() == status).count();
        }

        @Override
        public List<Appointment> findByOwner(Long visitorId, String wxOpenid, List<Integer> statuses,
                                             int offset, int limit) {
            return store.values().stream()
                    .filter(a -> (visitorId != null && visitorId.equals(a.getVisitorId()))
                            || (wxOpenid != null && wxOpenid.equals(a.getWxOpenid())))
                    .filter(a -> statuses == null || statuses.isEmpty() || statuses.contains(a.getStatus()))
                    .sorted((x, y) -> Long.compare(y.getId(), x.getId()))
                    .skip(Math.max(offset, 0))
                    .limit(Math.max(limit, 0))
                    .toList();
        }

        @Override
        public long countByOwner(Long visitorId, String wxOpenid, List<Integer> statuses) {
            return store.values().stream()
                    .filter(a -> (visitorId != null && visitorId.equals(a.getVisitorId()))
                            || (wxOpenid != null && wxOpenid.equals(a.getWxOpenid())))
                    .filter(a -> statuses == null || statuses.isEmpty() || statuses.contains(a.getStatus()))
                    .count();
        }

        @Override
        public Optional<Appointment> findInProgress(Long visitorId) {
            return store.values().stream()
                    .filter(a -> a.getVisitorId().equals(visitorId))
                    .filter(a -> Appointment.isInProgress(a.getStatus()))
                    .findFirst();
        }

        @Override
        public void insertMate(AppointmentMate mate) {
            mates.add(mate);
        }

        @Override
        public List<AppointmentMate> findMates(Long appointmentId) {
            return mates.stream().filter(m -> m.appointmentId().equals(appointmentId)).toList();
        }

        @Override
        public Optional<String> findMaxNoByPrefix(String prefix) {
            return store.values().stream().map(Appointment::getAppointmentNo)
                    .filter(n -> n.startsWith(prefix)).max(String::compareTo);
        }

        @Override
        public java.util.List<Long> findExpirableIds(java.time.LocalDateTime before, int limit) {
            return java.util.List.of();
        }

        @Override
        public java.util.List<com.fangke.visitor.appointment.model.Appointment> findActiveByVisitor(Long visitorId) {
            return java.util.List.of();
        }
    }

    static class FakeBlacklist implements BlacklistRepository {
        final List<String> blocked = new ArrayList<>();

        @Override
        public boolean isBlacklisted(int targetType, String targetHmac, LocalDateTime at) {
            return blocked.contains(targetHmac);
        }
    }

    private InMemoryVisitorRepository visitorRepo;
    private InMemoryAppointmentRepository appointmentRepo;
    private FakeBlacklist blacklist;
    private CryptoService crypto;
    private AppointmentService service;
    /** C-130：来访类型字典（交给 service 的 lambda 每次读取当前值，方便用例中途改配置）。 */
    private List<String> visitorTypes = List.of();

    @BeforeEach
    void setUp() {
        visitorRepo = new InMemoryVisitorRepository();
        appointmentRepo = new InMemoryAppointmentRepository();
        blacklist = new FakeBlacklist();
        visitorTypes = List.of();

        AppProperties props = new AppProperties();
        props.getCrypto().setAesKey("unit-aes");
        props.getCrypto().setHmacKey("unit-hmac");
        crypto = new CryptoService(props);

        VisitorService visitorService = new VisitorService(visitorRepo, crypto);
        VisitEmployeeResolver resolver = hmac -> Optional.of(9L);
        GateService gateService = new GateService(InMemoryGateRepository.withUnassigned(), props);
        service = new AppointmentService(appointmentRepo, visitorRepo, visitorService, resolver,
                blacklist, crypto, ApprovalStarter.noop(), gateService,
                new AppointmentGateService(new InMemoryAppointmentGateRepository(), gateService),
                areaId -> areaId != null && areaId == 1L ? Optional.of("一号库房") : Optional.empty(),
                () -> visitorTypes);
    }

    private AppointmentCreateRequest request(String visitorType, LocalDate date,
                                             List<AppointmentCreateRequest.MateInfo> mates) {
        return new AppointmentCreateRequest(
                VISIT_PHONE, "行政部", visitorType, "技术交流", "",
                date, LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("张三", VISITOR_ID, "13900139000", "某某科技", null),
                mates, "v1.0", null, null, null, null, null, null, null, null, null, null);
    }

    private AppointmentCreateRequest validRequest() {
        return request("商务", LocalDate.now().plusDays(1), List.of());
    }

    /* ---------------- 用例 ---------------- */

    @Test
    @DisplayName("访客自约：单号规则、待审批状态、主访客落 mate、同意记录")
    void createSelfBooking() {
        AppointmentView view = service.create(validRequest(), Appointment.SOURCE_SELF, "127.0.0.1", "junit");

        // 单号规则：A + 提交日期 yyyyMMdd + 5 位序号（docs/01 §6.2）
        assertTrue(view.appointmentNo().startsWith("A" + LocalDate.now().toString().replace("-", "")),
                view.appointmentNo());
        assertEquals(Appointment.PENDING_L1, view.status());
        assertEquals("待审批", view.statusText());
        assertEquals("张三", view.visitorName());
        assertEquals("110101********4477", view.visitorIdCardMask());
        assertTrue(view.canCancel());
        assertEquals(9L, appointmentRepo.store.values().iterator().next().getVisitEmployeeId());
        assertEquals(1, visitorRepo.consents.size());
    }

    @Test
    @DisplayName("区域关联：预约带区域时返回区域名，落库 area_id")
    void createWithArea() {
        AppointmentCreateRequest withArea = new AppointmentCreateRequest(
                VISIT_PHONE, "行政部", "商务", "技术交流", "",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("李四", VISITOR_ID, "13900139001", "某某科技", null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, 1L, null);

        AppointmentView view = service.create(withArea, Appointment.SOURCE_SELF, "ip", "ua");

        assertEquals(1L, view.areaId());
        assertEquals("一号库房", view.areaName());
        assertEquals(1L, appointmentRepo.store.values().iterator().next().getAreaId());
    }

    @Test
    @DisplayName("区域关联：不存在的区域被拒（4001）")
    void invalidAreaRejected() {
        AppointmentCreateRequest badArea = new AppointmentCreateRequest(
                VISIT_PHONE, "行政部", "商务", "技术交流", "",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("李四", VISITOR_ID, "13900139001", "某某科技", null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, 99L, null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(badArea, Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.PARAM_INVALID.code(), e.getCode());
    }

    @Test
    @DisplayName("C-131：备注随预约落库并回显（出入库台账字段）")
    void createWithRemark() {
        AppointmentCreateRequest withRemark = new AppointmentCreateRequest(
                VISIT_PHONE, "行政部", "商务", "技术交流", "",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("李四", VISITOR_ID, "13900139001", "某某科技", null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, null, "携带 2 箱样品");

        AppointmentView view = service.create(withRemark, Appointment.SOURCE_SELF, "ip", "ua");

        assertEquals("携带 2 箱样品", view.remark());
        assertEquals("携带 2 箱样品", appointmentRepo.store.values().iterator().next().getRemark());
    }

    @Test
    @DisplayName("C-130 来访类型按基础字典校验：配置了就用配置项，不认识的类型被拒")
    void visitorTypeFollowsDict() {
        visitorTypes = List.of("参观", "检修");

        AppointmentCreateRequest custom = new AppointmentCreateRequest(
                VISIT_PHONE, "行政部", "参观", "技术交流", "",
                LocalDate.now(), LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("赵六", VISITOR_ID, "13900139003", "某某科技", null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, null, null);
        AppointmentView view = service.create(custom, Appointment.SOURCE_SELF, "ip", "ua");
        assertEquals("参观", view.visitorType());

        // 字典里没有「商务」了 → 默认三项不再全放行
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(request("商务", LocalDate.now(), List.of()),
                        Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.PARAM_INVALID.code(), e.getCode());
        assertTrue(e.getMessage().contains("参观"));
    }

    @Test
    @DisplayName("C-83：被访人手机选填，不填也能提交预约")
    void createWithoutHostPhone() {
        AppointmentCreateRequest noHost = new AppointmentCreateRequest(
                null, "行政部", "商务", "技术交流", "",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("王五", VISITOR_ID, "13900139002", "某某科技", null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, null, null);

        AppointmentView view = service.create(noHost, Appointment.SOURCE_SELF, "ip", "ua");

        assertEquals(Appointment.PENDING_L1, view.status());
        assertNull(view.visitPhoneMask());
        assertNull(appointmentRepo.store.values().iterator().next().getVisitEmployeeId());
    }

    @Test
    @DisplayName("同一访客重复提交被拒（3002）")
    void duplicateInProgress() {
        service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua");
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.APPOINTMENT_DUPLICATED.code(), e.getCode());
    }

    @Test
    @DisplayName("过去的日期被拒（3001）")
    void pastDate() {
        BusinessException e = assertThrows(BusinessException.class, () -> service.create(
                request("商务", LocalDate.now().minusDays(1), List.of()),
                Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.SLOT_EXPIRED.code(), e.getCode());
    }

    @Test
    @DisplayName("超过 30 天被拒")
    void tooFarAhead() {
        BusinessException e = assertThrows(BusinessException.class, () -> service.create(
                request("商务", LocalDate.now().plusDays(31), List.of()),
                Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.PARAM_INVALID.code(), e.getCode());
    }

    @Test
    @DisplayName("访客类型非法被拒（未配置字典时兜底商务/施工/送货）")
    void invalidVisitorType() {
        BusinessException e = assertThrows(BusinessException.class, () -> service.create(
                request("旅游", LocalDate.now().plusDays(1), List.of()),
                Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.PARAM_INVALID.code(), e.getCode());
    }

    @Test
    @DisplayName("结束时间早于开始时间被拒")
    void invalidTimeRange() {
        AppointmentCreateRequest bad = new AppointmentCreateRequest(
                VISIT_PHONE, null, "商务", null, null,
                LocalDate.now().plusDays(1), LocalTime.of(11, 0), LocalTime.of(9, 0),
                new AppointmentCreateRequest.VisitorInfo("张三", VISITOR_ID, null, null, null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, null, null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(bad, Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.PARAM_INVALID.code(), e.getCode());
    }

    @Test
    @DisplayName("同行人只填姓名+手机号即可（不强制身份证），统一按「随行」落库")
    void matesOnlyNeedNameAndPhone() {
        AppointmentView view = service.create(
                request("商务", LocalDate.now().plusDays(1),
                        List.of(new AppointmentCreateRequest.MateInfo("李四", "13800001111", null),
                                new AppointmentCreateRequest.MateInfo("王五", null, null))),
                Appointment.SOURCE_SELF, "ip", "ua");

        assertEquals(2, view.mates().size());
        assertEquals("李四", view.mates().get(0).name());
        assertEquals(null, view.mates().get(0).idCardMask(), "没填证件号就是空，不再报错");
        assertEquals(3, appointmentRepo.mates.size(), "主访客 + 2 同行人");
        assertTrue(appointmentRepo.mates.stream().anyMatch(AppointmentMate::main));
        assertEquals(Appointment.MATE_TOGETHER, view.mateMode(), "同行人一律随行，不再区分各自刷证");
    }

    @Test
    @DisplayName("二维码默认开通：所有预约都带码，不需要访客勾选、也不需要单独审批")
    void qrEnabledByDefault() {
        AppointmentView view = service.create(
                request("商务", LocalDate.now().plusDays(1), List.of()),
                Appointment.SOURCE_SELF, "ip", "ua");

        assertTrue(view.qrRequested(), "默认申请（等价于默认开通）");
        assertTrue(view.qrApproved(), "审批通过后即可出示二维码");
    }

    @Test
    @DisplayName("命中黑名单被拒（3003）")
    void blacklisted() {
        blacklist.blocked.add(crypto.hmac(VISITOR_ID));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua"));
        assertEquals(ErrorCode.BLACKLISTED.code(), e.getCode());
    }

    @Test
    @DisplayName("员工代邀：一级自动通过（status=30），超过 7 天被拒")
    void invite() {
        AppointmentView view = service.createInvite(
                request("商务", LocalDate.now().plusDays(2), List.of()), 5L, "ip", "ua");
        assertEquals(Appointment.APPROVED, view.status());
        assertFalse(view.canCancel(), "已通过的单不能撤回");

        BusinessException e = assertThrows(BusinessException.class, () -> service.createInvite(
                request("商务", LocalDate.now().plusDays(8), List.of()),
                new java.util.Random().nextLong() + 100L, "ip", "ua"));
        assertEquals(ErrorCode.INVITE_LIMIT_EXCEEDED.code(), e.getCode());
    }

    @Test
    @DisplayName("撤回：待审批可撤回，已通过不可撤回")
    void cancel() {
        AppointmentView view = service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua");
        service.cancel(view.appointmentNo(), "临时有事");

        Appointment cancelled = appointmentRepo.findByNo(view.appointmentNo()).orElseThrow();
        assertEquals(Appointment.WITHDRAWN, cancelled.getStatus());
        assertEquals("临时有事", cancelled.getCancelReason());

        Appointment approved = appointmentRepo.store.values().iterator().next();
        approved.setStatus(Appointment.GRANTED);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.cancel(view.appointmentNo(), "再撤一次"));
        assertEquals(ErrorCode.STATUS_NOT_ALLOWED.code(), e.getCode());
    }

    @Test
    @DisplayName("现场登记：日期固定今天，时段默认现在到 23:59")
    void onsiteDefaults() {
        AppointmentCreateRequest noTime = new AppointmentCreateRequest(
                VISIT_PHONE, null, "施工", null, null,
                null, null, null,
                new AppointmentCreateRequest.VisitorInfo("王五", VISITOR_ID, null, null, null),
                List.of(), "v1.0", null, null, null, null, null, null, null, null, null, null);

        AppointmentView view = service.createOnsite(noTime, "ip", "ua");

        assertEquals(LocalDate.now().toString(), view.visitDate());
        assertTrue(view.startTime().endsWith(":")
                || view.startTime().contains(" "), view.startTime());
        assertEquals(Appointment.SOURCE_ONSITE,
                appointmentRepo.store.values().iterator().next().getSource());
    }

    @Test
    @DisplayName("访客档案按身份证号复用，不重复建档")
    void visitorReused() {
        AppointmentView first = service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua");
        appointmentRepo.store.values().iterator().next().setStatus(Appointment.CHECKED_OUT);

        AppointmentView second = service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua");

        assertEquals(1, visitorRepo.store.size(), "同一身份证只应有一个访客档案");
        assertNotNull(second.appointmentNo());
        assertTrue(!first.appointmentNo().equals(second.appointmentNo()));
    }

    /** 造一条指定状态的历史单（不走 create，避免「进行中的预约」互相拦截）。 */
    private Appointment seedAppointment(long id, Long visitorId, int status) {
        Appointment a = new Appointment();
        a.setId(id);
        a.setAppointmentNo("A" + id);
        a.setVisitorId(visitorId);
        a.setStatus(status);
        a.setVisitEmployeeId(9L);
        a.setStartTime(LocalDateTime.now());
        a.setEndTime(LocalDateTime.now().plusHours(2));
        appointmentRepo.store.put(id, a);
        return a;
    }

    @Test
    @DisplayName("我的预约分类：待审批/已审批/已签离/已撤销 按状态集合过滤，且有交集的不会漏")
    void listByVisitorStatusGroups() {
        // 先正经建一条（同时建立访客档案），再清空单据、换成各种状态的历史单
        service.create(validRequest(), Appointment.SOURCE_SELF, "ip", "ua");
        Long visitorId = appointmentRepo.store.values().iterator().next().getVisitorId();
        appointmentRepo.store.clear();

        seedAppointment(1L, visitorId, Appointment.PENDING_L1);    // 待审批
        seedAppointment(2L, visitorId, Appointment.PENDING_L2);    // 待审批
        seedAppointment(3L, visitorId, Appointment.GRANTED);       // 已审批（可通行）
        seedAppointment(4L, visitorId, Appointment.REJECTED);      // 已审批（驳回）
        seedAppointment(5L, visitorId, Appointment.EXPIRED);       // 已审批（过期）
        seedAppointment(6L, visitorId, Appointment.CHECKED_OUT);   // 已签离
        seedAppointment(7L, visitorId, Appointment.REVOKED);       // 已撤销
        seedAppointment(8L, visitorId, Appointment.WITHDRAWN);     // 已撤销（撤回）

        assertEquals(8, service.listByVisitor(visitorId, List.of(), 1, 50).getTotal(), "全部");

        PageResult<AppointmentView> pending = service.listByVisitor(visitorId, List.of(10, 20, 25), 1, 50);
        assertEquals(2, pending.getTotal());
        assertTrue(pending.getList().stream().allMatch(v -> v.status() == Appointment.PENDING_L1
                || v.status() == Appointment.PENDING_L2));

        PageResult<AppointmentView> approved = service.listByVisitor(visitorId, List.of(30, 35, 40, 60, 70), 1, 50);
        assertEquals(3, approved.getTotal(), "已审批 = 通过/可通行/已签到/驳回/过期");

        assertEquals(1, service.listByVisitor(visitorId, List.of(50), 1, 50).getTotal(), "已签离");
        assertEquals(2, service.listByVisitor(visitorId, List.of(80, 90), 1, 50).getTotal(), "已撤销含撤回");
    }

    private AppointmentCreateRequest requestWithOpenid(String openid) {
        return new AppointmentCreateRequest(
                VISIT_PHONE, "行政部", "商务", "技术交流", "",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(11, 0),
                new AppointmentCreateRequest.VisitorInfo("张三", VISITOR_ID, "13900139000", "某某科技", null),
                List.of(), "v1.0", null, null, null, null, null, null, null, openid, null, null, null, null);
    }

    @Test
    @DisplayName("微信归属：同一身份证从另一个微信提交，不抢占档案主微信，只记在本单上")
    void anotherWechatDoesNotStealVisitorBinding() {
        AppointmentView first = service.create(requestWithOpenid("wx-A"), Appointment.SOURCE_SELF, "ip", "ua");
        Appointment savedFirst = appointmentRepo.findByNo(first.appointmentNo()).orElseThrow();
        Long visitorId = savedFirst.getVisitorId();
        assertEquals("wx-A", visitorRepo.mainOpenid.get(visitorId), "首个微信成为档案主微信");
        assertEquals("wx-A", savedFirst.getWxOpenid());
        service.cancel(first.appointmentNo(), "test");

        AppointmentView second = service.create(requestWithOpenid("wx-B"), Appointment.SOURCE_SELF, "ip", "ua");
        Appointment savedSecond = appointmentRepo.findByNo(second.appointmentNo()).orElseThrow();
        assertEquals(visitorId, savedSecond.getVisitorId(), "同一身份证复用同一访客档案");
        assertEquals("wx-A", visitorRepo.mainOpenid.get(visitorId), "档案主微信仍是 wx-A，不被 wx-B 抢占");
        assertEquals("wx-B", savedSecond.getWxOpenid(), "这一单记在提交者 wx-B 名下");

        // 档案主人 wx-A 看得到自己名下全部预约；代提交的 wx-B 只看到自己提交的那一单；无关微信看不到
        assertEquals(2, service.listByVisitor(visitorId, "wx-A", List.of(), 1, 50).getTotal());
        PageResult<AppointmentView> byB = service.listByVisitor(null, "wx-B", List.of(), 1, 50);
        assertEquals(1, byB.getTotal());
        assertEquals(second.appointmentNo(), byB.getList().get(0).appointmentNo(),
                "wx-B 不能继承 wx-A 的历史预约（如 12-02 的旧单）");
        assertEquals(0, service.listByVisitor(null, "wx-C", List.of(), 1, 50).getTotal());
    }
}
