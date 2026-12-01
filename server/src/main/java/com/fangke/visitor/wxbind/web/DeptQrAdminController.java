package com.fangke.visitor.wxbind.web;

import com.fangke.visitor.audit.AuditLog;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.security.RoleGuard;
import com.fangke.visitor.wxbind.repository.DeptQrRepository;
import com.fangke.visitor.wxbind.service.DeptQrService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端「部门二维码」页面（整改第 11 项）。
 *
 * <p>按甲方口径统一叫「部门二维码」：9 个部门各一张码，员工扫码后获得该部门的审批身份；
 * 不设有效期，靠「重新生成」让旧码失效。
 */
@RestController
@RequestMapping("/api/admin/dept-qr")
public class DeptQrAdminController {

    private final DeptQrService service;

    public DeptQrAdminController(DeptQrService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<DeptQrRepository.DeptQrRow>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping("/{deptId}/regenerate")
    @AuditLog(module = "DEPT_QR", action = "REGENERATE")
    public ApiResponse<DeptQrRepository.DeptQrRow> regenerate(@PathVariable Long deptId,
                                                              HttpServletRequest request) {
        return ApiResponse.ok(service.regenerate(deptId, RoleGuard.currentUserId(request)));
    }

    /** 小程序码：微信扫码直达小程序「绑定身份」页（链接二维码扫了只会打开网页）。 */
    @GetMapping("/{deptId}/wxacode")
    public ApiResponse<DeptQrService.WxacodeView> wxacode(@PathVariable Long deptId) {
        return ApiResponse.ok(service.wxacode(deptId));
    }
}
