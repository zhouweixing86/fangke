package com.fangke.visitor.employee.web;

import com.fangke.visitor.audit.AuditLog;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.employee.dto.EmployeeRequest;
import com.fangke.visitor.employee.dto.EmployeeView;
import com.fangke.visitor.employee.dto.ImportResult;
import com.fangke.visitor.employee.model.EmployeeFace;
import com.fangke.visitor.employee.service.EmployeeDispatchService;
import com.fangke.visitor.employee.service.EmployeeService;
import com.fangke.visitor.security.AuthInterceptor;
import com.fangke.visitor.storage.StorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 员工管理接口（docs/11 §5.1）。
 */
@RestController
@RequestMapping("/api/admin/employee")
public class EmployeeController {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EmployeeController.class);

    private final EmployeeService service;
    private final EmployeeDispatchService dispatchService;
    private final StorageService storage;

    public EmployeeController(EmployeeService service, EmployeeDispatchService dispatchService,
                              StorageService storage) {
        this.service = service;
        this.dispatchService = dispatchService;
        this.storage = storage;
    }

    @GetMapping
    public ApiResponse<PageResult<EmployeeView>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Long deptId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            /** active＝在职名单（默认）；deleted＝删除历史 */
            @RequestParam(required = false) String view) {
        if ("deleted".equalsIgnoreCase(view)) {
            return ApiResponse.ok(service.listDeleted(keyword, deptId, page, size));
        }
        return ApiResponse.ok(service.list(keyword, status, deptId, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<EmployeeView> detail(@PathVariable Long id) {
        return ApiResponse.ok(service.view(id));
    }

    @PostMapping
    @AuditLog(module = "EMPLOYEE", action = "CREATE")
    public ApiResponse<EmployeeView> create(@RequestBody EmployeeRequest request, HttpServletRequest http) {
        var employee = service.create(request, uid(http));
        // 入职即下发：建授权 + 推名单（失败只记日志，不回滚档案）
        dispatchService.syncQuietly(employee);
        return ApiResponse.ok(service.toView(employee));
    }

    @PutMapping("/{id}")
    @AuditLog(module = "EMPLOYEE", action = "UPDATE")
    public ApiResponse<EmployeeView> update(@PathVariable Long id,
                                            @RequestBody EmployeeRequest request,
                                            HttpServletRequest http) {
        var employee = service.update(id, request, uid(http));
        dispatchService.syncQuietly(employee);
        return ApiResponse.ok(service.toView(employee));
    }

    /** 停用（不物理删除），同时取消其通行资格（BR-E-007）。 */
    @DeleteMapping("/{id}")
    @AuditLog(module = "EMPLOYEE", action = "STOP")
    public ApiResponse<Void> stop(@PathVariable Long id, HttpServletRequest http) {
        var employee = service.stop(id, uid(http));
        try {
            dispatchService.revoke(employee, uid(http));
        } catch (Exception e) {
            // 设备不可达时仍然完成停用，由每天的对账兜底
        }
        return ApiResponse.ok();
    }

    /**
     * 物理删除（整改第 7 项）：先撤销授权、从设备删名单，再删档案。
     *
     * <p>与 {@link #stop} 的区别：停用只是状态变更、档案还在；这里是真删，不可恢复。
     */
    @DeleteMapping("/{id}/permanent")
    @AuditLog(module = "EMPLOYEE", action = "DELETE")
    public ApiResponse<Void> purge(@PathVariable Long id, HttpServletRequest http) {
        // 彻底删除只针对「删除历史」里的员工：软删过的档案用 get() 查不到（带 deleted_at IS NULL），
        // 以前这里直接 get() 会报「员工不存在：254」，现场以为是数据坏了。
        var employee = service.getIncludingDeleted(id);
        try {
            dispatchService.revoke(employee, uid(http));
        } catch (Exception e) {
            // 设备不可达时仍然完成删除，由每天的对账兜底
            log.warn("删除员工前撤销授权失败 id={}：{}", id, e.getMessage());
        }
        service.purge(id, uid(http));
        return ApiResponse.ok();
    }

    /** 恢复在职：状态改回在职，并把授权与名单重新下发一遍（等价于重新新增）。 */
    @PostMapping("/{id}/enable")
    @AuditLog(module = "EMPLOYEE", action = "ENABLE")
    public ApiResponse<EmployeeView> enable(@PathVariable Long id, HttpServletRequest http) {
        var employee = service.enable(id, uid(http));
        dispatchService.syncQuietly(employee);
        return ApiResponse.ok(service.toView(employee));
    }

    /** 手动同步单个员工名单（排查"员工刷不开"时用）。 */
    @PostMapping("/{id}/sync")
    @AuditLog(module = "EMPLOYEE", action = "SYNC")
    public ApiResponse<EmployeeDispatchService.SyncResult> sync(@PathVariable Long id) {
        return ApiResponse.ok(dispatchService.sync(service.get(id)));
    }

    /** 一键全量同步：在岗员工全部下发、停用员工全部撤销。 */
    @PostMapping("/sync-all")
    @AuditLog(module = "EMPLOYEE", action = "SYNC_ALL")
    public ApiResponse<EmployeeDispatchService.SyncResult> syncAll() {
        return ApiResponse.ok(dispatchService.syncAll());
    }

    /** Excel 批量导入，返回逐行错误。 */
    @PostMapping("/import")
    @AuditLog(module = "EMPLOYEE", action = "IMPORT")
    public ApiResponse<ImportResult> importExcel(@RequestPart("file") MultipartFile file,
                                                 HttpServletRequest http) throws IOException {
        if (file == null || file.isEmpty()) {
            return ApiResponse.fail(com.fangke.visitor.common.ErrorCode.PARAM_MISSING.code(), "请上传 Excel 文件");
        }
        try (var in = file.getInputStream()) {
            ImportResult result = service.importExcel(in, uid(http));
            // 导入进来的人也要能刷脸进厂区：成功即触发一次全量同步
            if (result.success() > 0) {
                try {
                    dispatchService.syncAll();
                } catch (Exception e) {
                    log.warn("导入后同步员工名单失败：{}", e.getMessage());
                }
            }
            return ApiResponse.ok(result);
        }
    }

    /** 直接上传照片文件（表单上传）。 */
    @PostMapping("/{id}/face")
    @AuditLog(module = "EMPLOYEE", action = "UPLOAD_FACE")
    public ApiResponse<EmployeeFace> uploadFace(@PathVariable Long id,
                                                @RequestPart("file") MultipartFile file,
                                                HttpServletRequest http) throws IOException {
        if (file == null || file.isEmpty()) {
            return ApiResponse.fail(com.fangke.visitor.common.ErrorCode.PARAM_MISSING.code(), "请选择照片");
        }
        EmployeeFace face = service.bindFace(id, null, file.getBytes(), uid(http));
        // 换了照片要重新下发，设备才能刷脸
        dispatchService.syncQuietly(service.get(id));
        return ApiResponse.ok(face);
    }

    /** 前端直传后用 ossKey 绑定。 */
    @PostMapping("/{id}/face/by-key")
    @AuditLog(module = "EMPLOYEE", action = "BIND_FACE")
    public ApiResponse<EmployeeFace> bindFaceByKey(@PathVariable Long id,
                                                   @RequestBody Map<String, String> body,
                                                   HttpServletRequest http) {
        String ossKey = body == null ? null : body.get("ossKey");
        if (ossKey == null || ossKey.isBlank()) {
            return ApiResponse.fail(com.fangke.visitor.common.ErrorCode.PARAM_MISSING.code(), "ossKey 不能为空");
        }
        byte[] data = storage.getObject(ossKey);
        EmployeeFace face = service.bindFace(id, ossKey, data, uid(http));
        dispatchService.syncQuietly(service.get(id));
        return ApiResponse.ok(face);
    }

    /**
     * 批量删除（2026-12-04）：改为**可恢复**的删除 —— 撤授权、从设备删名单、打 deleted_at 标记，
     * 档案与照片保留，之后可在「删除历史」里恢复或彻底删除。
     */
    @PostMapping("/batch-delete")
    @AuditLog(module = "EMPLOYEE", action = "BATCH_DELETE")
    public ApiResponse<Map<String, Object>> batchDelete(@RequestBody BatchRequest body,
                                                        HttpServletRequest http) {
        Long operator = uid(http);
        return ApiResponse.ok(batchOperation(body, id -> {
            var employee = service.get(id);
            try {
                dispatchService.revoke(employee, operator);
            } catch (Exception e) {
                // 设备不可达时仍然完成删除，由每天的对账兜底
                log.warn("批量删除前撤销授权失败 id={}：{}", id, e.getMessage());
            }
            service.softDelete(id, operator);
        }));
    }

    /** 批量恢复在职：部门和岗位可重新选择（非必填，不传则沿用原值）。 */
    @PostMapping("/batch-restore")
    @AuditLog(module = "EMPLOYEE", action = "BATCH_RESTORE")
    public ApiResponse<Map<String, Object>> batchRestore(@RequestBody BatchRestoreRequest body,
                                                         HttpServletRequest http) {
        Long operator = uid(http);
        Long deptId = body == null ? null : body.deptId();
        String title = body == null ? null : body.title();
        return ApiResponse.ok(batchOperation(new BatchRequest(body == null ? null : body.ids()),
                id -> {
                    var restored = service.restore(id, deptId, title, operator);
                    // 恢复了就要能重新通行：补授权并推名单
                    dispatchService.syncQuietly(restored);
                }));
    }

    /** 批量彻底删除（仅删除历史可用）：真删档案、照片与引用，不可恢复。 */
    @PostMapping("/batch-purge")
    @AuditLog(module = "EMPLOYEE", action = "BATCH_PURGE")
    public ApiResponse<Map<String, Object>> batchPurge(@RequestBody BatchRequest body,
                                                       HttpServletRequest http) {
        Long operator = uid(http);
        return ApiResponse.ok(batchOperation(body, id -> service.purge(id, operator)));
    }

    private Map<String, Object> batchOperation(BatchRequest body, java.util.function.Consumer<Long> action) {
        List<Long> ids = body == null || body.ids() == null ? List.of() : body.ids();
        int ok = 0;
        List<String> errors = new java.util.ArrayList<>();
        for (Long id : ids) {
            try {
                action.accept(id);
                ok++;
            } catch (Exception e) {
                errors.add("id=" + id + "：" + e.getMessage());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", ok);
        result.put("failed", errors.size());
        result.put("errors", errors);
        return result;
    }

    public record BatchRequest(List<Long> ids) {
    }

    /** 批量恢复请求：可选的新部门与岗位。 */
    public record BatchRestoreRequest(List<Long> ids, Long deptId, String title) {
    }

    /** 导出员工名单（含人脸照片；手机号/身份证号按甲方要求明文，仅管理员可用，写审计）。 */
    @GetMapping("/export")
    @AuditLog(module = "EMPLOYEE", action = "EXPORT")
    public void export(jakarta.servlet.http.HttpServletResponse response, HttpServletRequest http,
                       /** 勾选导出：ids 为空则导出全部 */
                       @RequestParam(required = false) String ids) throws IOException {
        com.fangke.visitor.security.RoleGuard.requireAdmin(http);
        List<Long> idList = ids == null || ids.isBlank() ? List.of()
                : java.util.Arrays.stream(ids.split(","))
                        .map(String::trim).filter(s -> !s.isEmpty())
                        .map(Long::valueOf).toList();
        service.exportWithPhotos(response, uid(http), idList);
    }

    /** 照片历史（整改：管理端要能看到已上传的照片本身，不只是元信息）。 */
    @GetMapping("/{id}/face/history")
    public ApiResponse<List<Map<String, Object>>> faceHistory(@PathVariable Long id) {        List<Map<String, Object>> list = service.faceHistory(id).stream().map(face -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", face.id());
            item.put("employeeId", face.employeeId());
            item.put("width", face.width());
            item.put("height", face.height());
            item.put("sizeBytes", face.sizeBytes());
            item.put("current", face.current());
            item.put("createdAt", face.createdAt());
            item.put("url", previewUrl(face.ossKey()));
            item.put("stdUrl", previewUrl(face.ossKeyStd()));
            return item;
        }).toList();
        return ApiResponse.ok(list);
    }

    /** 私有桶必须走预签名；存储没配好时返回空串，前端显示占位而不是裂图。 */
    private String previewUrl(String key) {
        if (key == null || key.isBlank() || !storage.configured()) {
            return "";
        }
        try {
            return storage.presignGet(key, java.time.Duration.ofMinutes(30));
        } catch (Exception e) {
            log.warn("员工照片预签名失败 key={}：{}", key, e.getMessage());
            return "";
        }
    }

    /** 直传预签名（前端 PUT 到 MinIO，不经应用服务器）。 */
    @PostMapping("/{id}/face/presign")
    public ApiResponse<Map<String, Object>> presign(@PathVariable Long id,
                                                    @RequestParam(required = false) String fileName) {
        return ApiResponse.ok(service.presignUpload(id, fileName));
    }

    private Long uid(HttpServletRequest request) {
        Object uid = request.getAttribute(AuthInterceptor.ATTR_USER_ID);
        return uid instanceof Long l ? l : null;
    }
}
