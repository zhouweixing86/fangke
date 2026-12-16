package com.fangke.visitor.appointment.web;

import com.fangke.visitor.appointment.dto.AppointmentCreateRequest;
import com.fangke.visitor.appointment.dto.AppointmentView;
import com.fangke.visitor.appointment.dto.ConsentRequest;
import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.repository.AppointmentRepository;
import com.fangke.visitor.appointment.service.AppointmentService;
import com.fangke.visitor.appointment.service.VisitorService;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.employee.service.EmployeeValidator;
import com.fangke.visitor.employee.repository.EmployeeRepository;
import com.fangke.visitor.employee.service.DeptService;
import com.fangke.visitor.security.AppAuthInterceptor;
import com.fangke.visitor.security.CryptoService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 访客端预约接口（docs/11 §2）。
 *
 * <p><b>鉴权</b>：{@code /api/app/**} 由 {@link AppAuthInterceptor} 校验 App token；
 * 公开接口只有 登录/验证码、隐私同意、现场自助登记，以及首次提交预约（POST /appointment）。
 * 读/撤回/取码都要求登录，并做归属校验。
 */
@RestController
@RequestMapping("/api/app")
public class AppVisitorController {

    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AppointmentService appointmentService;
    private final VisitorService visitorService;
    private final AppointmentRepository appointmentRepository;
    private final EmployeeRepository employeeRepository;
    private final DeptService deptService;
    private final CryptoService crypto;
    private final com.fangke.visitor.wxbind.repository.WxBindingRepository wxBindingRepository;

    public AppVisitorController(AppointmentService appointmentService, VisitorService visitorService,
                                AppointmentRepository appointmentRepository,
                                EmployeeRepository employeeRepository, DeptService deptService,
                                CryptoService crypto,
                                com.fangke.visitor.wxbind.repository.WxBindingRepository wxBindingRepository) {
        this.appointmentService = appointmentService;
        this.visitorService = visitorService;
        this.appointmentRepository = appointmentRepository;
        this.employeeRepository = employeeRepository;
        this.deptService = deptService;
        this.crypto = crypto;
        this.wxBindingRepository = wxBindingRepository;
    }

    /**
     * 被访人手机号 → 自动匹配被访人（访客预约表单里「被访人」只读，由手机号带出）。
     *
     * <p>公开接口：只返回姓名/职务/部门，不返回任何可回溯的手机号或证件号。
     */
    @GetMapping("/employee/lookup")
    public ApiResponse<Map<String, Object>> lookupEmployee(@RequestParam String phone) {
        String normalized = EmployeeValidator.validatePhone(phone);
        if (normalized == null) {
            throw new BusinessException(ErrorCode.PHONE_INVALID, "手机号格式不正确");
        }
        Map<String, Object> view = new java.util.LinkedHashMap<>();
        var employee = employeeRepository.findByPhoneHmac(crypto.hmac(normalized));
        if (employee.isEmpty()) {
            view.put("matched", false);
            view.put("message", "该手机号不是本厂员工，请向被访人确认");
            return ApiResponse.ok(view);
        }
        var e = employee.get();
        if (e.getStatus() != com.fangke.visitor.employee.model.Employee.STATUS_ACTIVE) {
            view.put("matched", false);
            view.put("message", "该员工当前不在岗，无法接待来访");
            return ApiResponse.ok(view);
        }
        view.put("matched", true);
        view.put("name", e.getName());
        view.put("title", e.getTitle() == null ? "" : e.getTitle());
        view.put("deptName", deptName(e.getDeptId()));
        return ApiResponse.ok(view);
    }

    private String deptName(Long deptId) {
        if (deptId == null) {
            return "";
        }
        try {
            return deptService.require(deptId).name();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 隐私告知同意（首次使用必须单独同意）。 */
    @PostMapping("/privacy/agree")
    public ApiResponse<Map<String, Object>> agree(@RequestBody ConsentRequest request, HttpServletRequest http) {
        if (request == null || request.idCard() == null) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "身份证号不能为空");
        }
        String idCard = EmployeeValidator.validateIdCard(request.idCard());
        var visitor = visitorService.resolveOrCreate(
                EmployeeValidator.requireText(request.name(), "姓名"),
                idCard,
                EmployeeValidator.validatePhone(request.phone()),
                request.company());
        visitorService.agree(visitor.getId(), request.consentType() == null ? 1 : request.consentType(),
                request.version() == null ? "v1.0" : request.version(),
                http.getRemoteAddr(), http.getHeader("User-Agent"));
        return ApiResponse.ok(Map.of(
                "agreed", true,
                "visitorId", visitor.getId(),
                "agreedAt", DATETIME.format(LocalDateTime.now())));
    }

    /** 提交预约（访客自约）。 */
    @PostMapping("/appointment")
    public ApiResponse<AppointmentView> create(@RequestBody AppointmentCreateRequest request,
                                               HttpServletRequest http) {
        return ApiResponse.ok(appointmentService.create(request, 1,
                http.getRemoteAddr(), http.getHeader("User-Agent")));
    }

    /** 员工代邀（一级自动通过，有效期上限 7 天）。员工身份取自 App token。 */
    @PostMapping("/appointment/invite")
    public ApiResponse<AppointmentView> invite(@RequestBody AppointmentCreateRequest request,
                                               @RequestParam(required = false) Long employeeId,
                                               HttpServletRequest http) {
        Long inviter = AppAuthInterceptor.isEmployee(http)
                ? AppAuthInterceptor.subjectId(http)
                : employeeId;
        if (inviter == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先以员工身份登录");
        }
        return ApiResponse.ok(appointmentService.createInvite(request, inviter,
                http.getRemoteAddr(), http.getHeader("User-Agent")));
    }

    /** 现场自助登记（扫码进入，source=3）。 */
    @PostMapping("/onsite/appointment")
    public ApiResponse<AppointmentView> onsite(@RequestBody AppointmentCreateRequest request,
                                               HttpServletRequest http) {
        return ApiResponse.ok(appointmentService.createOnsite(request,
                http.getRemoteAddr(), http.getHeader("User-Agent")));
    }

    /** 我的预约（按 App token 里的访客身份查询，不再接受 visitorId 入参）。 */
    @GetMapping("/appointment")
    public ApiResponse<PageResult<AppointmentView>> list(
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String statuses,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest http) {
        // 整改第 19 项：不再要求先被授予访客身份；员工/微信登录也能看到自己的申请。
        // 2026-12-16：「我的预约」= 自己名下的访客档案预约 + 自己微信提交的单（appointment.wx_openid）。
        // 以前只按访客档案查，而档案的 wx_openid 是单一槽位、谁提交谁抢占：
        // 原微信看不到自己的单，提交别人身份证的微信反而继承了那人的全部历史。
        String openid = openidOf(http);
        Long visitorId = resolveVisitorId(http, openid);
        if (visitorId == null && openid == null) {
            return ApiResponse.ok(PageResult.of(0, Math.max(page, 1), Math.max(size, 1),
                    java.util.List.<AppointmentView>of()));
        }
        // 兼容两种写法：status=50（单状态）与 statuses=20,25（页签是一组状态）
        java.util.List<Integer> codes = parseStatuses(statuses);
        if (codes.isEmpty() && status != null) {
            codes = java.util.List.of(status);
        }
        return ApiResponse.ok(appointmentService.listByVisitor(visitorId, openid, codes, page, size));
    }

    /** 解析 {@code statuses=20,25}；非法/空返回空集合（= 全部）。 */
    private static java.util.List<Integer> parseStatuses(String raw) {
        if (raw == null || raw.isBlank()) {
            return java.util.List.of();
        }
        java.util.List<Integer> codes = new java.util.ArrayList<>();
        for (String part : raw.split(",")) {
            String text = part.trim();
            if (text.isEmpty()) {
                continue;
            }
            try {
                codes.add(Integer.parseInt(text));
            } catch (NumberFormatException ignored) {
                // 忽略非法片段，不让一个错值把整页数据打空
            }
        }
        return codes;
    }

    /**
     * 当前登录人对应的访客档案 id。
     *
     * <p>2026-12-16 起，微信登录的 token 里带 {@code openid} claim，访客身份<b>以档案主微信（openid）为准</b>：
     * 旧口径下 visitor.wx_openid 会被后来提交的微信抢占，抢占期间签发的 token 里 uid 指向的是别人的档案，
     * 不能全信。没有 openid claim 的老 token 在过期前沿用 uid 兼容。
     * 员工/审批人身份按 openid → 员工手机号 → 脱敏手机号三级回退。
     */
    private Long resolveVisitorId(HttpServletRequest http, String openid) {
        Long subjectId = AppAuthInterceptor.subjectId(http);
        boolean visitorRole = AppAuthInterceptor.isVisitor(http);
        if (visitorRole && openid != null) {
            return visitorService.findIdByOpenid(openid);
        }
        if (visitorRole && subjectId != null && subjectId > 0) {
            return subjectId;
        }
        if (openid != null) {
            Long byOpenid = visitorService.findIdByOpenid(openid);
            if (byOpenid != null) {
                return byOpenid;
            }
        }
        // 员工身份：用员工档案的手机号 HMAC 反查（token 里的手机号是脱敏值，不能直接用）
        if (subjectId != null && subjectId > 0) {
            var employee = employeeRepository.findById(subjectId).orElse(null);
            if (employee != null) {
                Long byPhone = visitorService.findIdByPhoneHmac(employee.getPhoneHmac());
                if (byPhone != null) {
                    return byPhone;
                }
            }
        }
        return visitorService.findIdByPhone(AppAuthInterceptor.phone(http));
    }

    /** 当前 token 对应的微信 openid：优先 token 里的 claim，老 token / 手机号登录回落到 wx_binding。 */
    private String openidOf(HttpServletRequest http) {
        String openid = AppAuthInterceptor.openid(http);
        if (openid != null) {
            return openid;
        }
        Long bindId = AppAuthInterceptor.bindId(http);
        if (bindId != null) {
            return wxBindingRepository.findById(bindId)
                    .map(com.fangke.visitor.wxbind.repository.WxBindingRepository.Binding::openid)
                    .orElse(null);
        }
        return null;
    }

    @GetMapping("/appointment/{appointmentNo}")
    public ApiResponse<AppointmentView> detail(@PathVariable String appointmentNo,
                                               HttpServletRequest http) {
        requireOwned(appointmentNo, http);
        return ApiResponse.ok(appointmentService.detail(appointmentNo));
    }

    /** 撤回申请（仅待审批状态可撤回）。 */
    @PostMapping("/appointment/{appointmentNo}/cancel")
    public ApiResponse<Void> cancel(@PathVariable String appointmentNo,
                                    @RequestBody(required = false) Map<String, String> body,
                                    HttpServletRequest http) {
        requireOwned(appointmentNo, http);
        appointmentService.cancel(appointmentNo, body == null ? null : body.get("reason"));
        return ApiResponse.ok();
    }

    /** 归属校验：访客只能看自己的单，员工只能看“被访人是我”的单。 */
    private Appointment requireOwned(String appointmentNo, HttpServletRequest request) {
        Appointment appointment = appointmentRepository.findByNo(appointmentNo)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "预约单不存在：" + appointmentNo));
        Long subjectId = AppAuthInterceptor.subjectId(request);
        String openid = openidOf(request);
        Long ownVisitorId = resolveVisitorId(request, openid);
        boolean owner = java.util.Objects.equals(appointment.getVisitorId(), ownVisitorId)
                // 2026-12-16：这一单就是我当前微信提交的
                || (openid != null && openid.equals(appointment.getWxOpenid()));
        if (!owner && !AppAuthInterceptor.isVisitor(request) && subjectId != null && subjectId > 0) {
            // 员工身份：被访人是我
            owner = java.util.Objects.equals(appointment.getVisitEmployeeId(), subjectId);
        }
        if (!owner) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能查看自己的预约");
        }
        return appointment;
    }
}
