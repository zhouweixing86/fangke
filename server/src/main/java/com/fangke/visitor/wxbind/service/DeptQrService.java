package com.fangke.visitor.wxbind.service;

import com.fangke.visitor.app.auth.service.AppAuthService;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.employee.repository.EmployeeRepository;
import com.fangke.visitor.employee.service.EmployeeValidator;
import com.fangke.visitor.security.CryptoService;
import com.fangke.visitor.wxbind.repository.DeptQrRepository;
import com.fangke.visitor.wxbind.repository.WxBindingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 部门二维码（整改第 11 项）：管理端生成／重置，小程序扫码绑定。
 *
 * <p>统一名称按甲方要求就是「部门二维码」，代码里不再出现「角色二维码 / 部门身份码」两种叫法（L8）。
 */
@Service
public class DeptQrService {

    private static final Logger log = LoggerFactory.getLogger(DeptQrService.class);

    private final DeptQrRepository repository;
    private final WxBindingRepository wxBindingRepository;
    private final EmployeeRepository employeeRepository;
    private final CryptoService crypto;
    private final AppAuthService appAuthService;
    private final WxacodeService wxacodeService;

    public DeptQrService(DeptQrRepository repository, WxBindingRepository wxBindingRepository,
                         EmployeeRepository employeeRepository, CryptoService crypto,
                         AppAuthService appAuthService, WxacodeService wxacodeService) {
        this.repository = repository;
        this.wxBindingRepository = wxBindingRepository;
        this.employeeRepository = employeeRepository;
        this.crypto = crypto;
        this.appAuthService = appAuthService;
        this.wxacodeService = wxacodeService;
    }

    /** 小程序码结果：未配置 AppID 时 configured=false，前端回退成链接二维码。 */
    public record WxacodeView(boolean configured, String imageBase64, String hint) {
    }

    /** 部门二维码的小程序码（扫了直接进小程序「绑定身份」页并带上部门令牌）。 */
    public WxacodeView wxacode(long deptId) {
        if (!wxacodeService.configured()) {
            return new WxacodeView(false, null,
                    "未配置小程序 AppID/Secret，暂用链接二维码；配置 WX_APP_ID/WX_SECRET 后自动切换为小程序码");
        }
        DeptQrRepository.DeptQrRow row = repository.findByDeptId(deptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "部门不存在：" + deptId));
        if (row.token() == null || row.token().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "该部门还没有二维码，请先生成");
        }
        // scene 上限 32 字符：令牌本身就是 32 位十六进制，不能再加前缀
        String scene = row.token().length() > 32 ? row.token().substring(0, 32) : row.token();
        return new WxacodeView(true, wxacodeService.unlimitedBase64("pages/bind/bind", scene), null);
    }

    /** 扫码绑定结果：直接返回新 token，扫码人无需再登录一次。 */
    public record DeptBindResult(String deptName, List<Long> deptIds, AppAuthService.WxLoginResult login) {
    }

    public List<DeptQrRepository.DeptQrRow> list() {
        return repository.list();
    }

    /** 生成／重置某部门的二维码；重置后旧码立即失效（甲方 L3）。 */
    @Transactional
    public DeptQrRepository.DeptQrRow regenerate(Long deptId, Long operatorId) {
        if (deptId == null) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "部门不能为空");
        }
        repository.findByDeptId(deptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "部门不存在：" + deptId));
        String token = UUID.randomUUID().toString().replace("-", "");
        repository.upsertToken(deptId, token, operatorId);
        log.info("重置部门二维码 deptId={} operator={}", deptId, operatorId);
        return repository.findByDeptId(deptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR, "部门二维码生成失败"));
    }

    /** 扫码预览：token 有效则返回该部门，方便小程序显示「即将绑定：物资管理」。 */
    public DeptQrRepository.DeptQrRow requireByToken(String token) {
        return repository.findByToken(token)
                .filter(row -> row.token() != null)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "二维码无效或已重置，请向部门负责人索取最新的部门二维码"));
    }

    /**
     * 扫码绑定部门身份：登记姓名 + 手机号，写 wx_binding 与 wx_binding_dept。
     *
     * <p>姓名即审批单上「分管处领导」显示的名字（甲方 L9：显示扫码人自己填的名字）；
     * 一人可以扫多个部门的码，审批时按申请单所属部门自动确定身份（甲方 L4/L7）。
     */
    @Transactional
    public DeptBindResult bind(String token, String wxCode, String name, String phone) {
        DeptQrRepository.DeptQrRow qr = requireByToken(EmployeeValidator.requireText(token, "二维码令牌"));
        String userName = EmployeeValidator.requireText(name, "姓名");
        String normalized = EmployeeValidator.validatePhone(EmployeeValidator.requireText(phone, "手机号"));
        if (normalized == null) {
            throw new BusinessException(ErrorCode.PHONE_INVALID, "手机号格式不正确");
        }
        String openid = appAuthService.resolveOpenid(wxCode);
        String phoneHmac = crypto.hmac(normalized);
        Long employeeId = employeeRepository.findByPhoneHmacAnyStatus(phoneHmac)
                .map(e -> e.getId()).orElse(null);

        long bindingId = wxBindingRepository.upsertBinding(openid, userName, crypto.encrypt(normalized),
                CryptoService.maskPhone(normalized), phoneHmac, employeeId);
        repository.bindDept(bindingId, qr.deptId(), qr.deptName(), userName, qr.qrId());
        List<Long> deptIds = repository.findDeptIdsByBinding(bindingId);
        log.info("微信部门绑定 openid={} 姓名={} 部门={} 已绑部门={} 员工={}",
                openid, userName, qr.deptName(), deptIds, employeeId);
        return new DeptBindResult(qr.deptName(), deptIds, appAuthService.loginByOpenid(openid));
    }
}
