package com.fangke.visitor.employee.service;

import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.common.PlateNo;
import com.fangke.visitor.employee.dto.EmployeeRequest;
import com.fangke.visitor.employee.dto.EmployeeView;
import com.fangke.visitor.employee.dto.ImportResult;
import com.fangke.visitor.employee.model.Employee;
import com.fangke.visitor.employee.model.EmployeeFace;
import com.fangke.visitor.employee.repository.DeptRepository;
import com.fangke.visitor.employee.repository.EmployeeFaceRepository;
import com.fangke.visitor.employee.repository.EmployeeRepository;
import com.fangke.visitor.security.CryptoService;
import com.fangke.visitor.storage.StorageService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 员工管理（M2）：增删改查、Excel 导入、照片校验压缩与绑定。
 */
@Service
public class EmployeeService {

    private static final Logger log = LoggerFactory.getLogger(EmployeeService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_PATH = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private final EmployeeRepository repository;
    private final EmployeeFaceRepository faceRepository;
    private final DeptRepository deptRepository;
    private final CryptoService crypto;
    private final StorageService storage;
    private final PhotoValidator photoValidator;

    public EmployeeService(EmployeeRepository repository,
                           EmployeeFaceRepository faceRepository,
                           DeptRepository deptRepository,
                           CryptoService crypto,
                           StorageService storage,
                           PhotoValidator photoValidator) {
        this.repository = repository;
        this.faceRepository = faceRepository;
        this.deptRepository = deptRepository;
        this.crypto = crypto;
        this.storage = storage;
        this.photoValidator = photoValidator;
    }

    /* ---------------- 增删改查 ---------------- */

    @Transactional
    public Employee create(EmployeeRequest request, Long operatorId) {
        // 工号不再由界面填写（整改第 1 项）：留空时直接用人员编号顶替，库中唯一约束不变
        String inputEmpNo = request.empNo() == null || request.empNo().isBlank()
                ? null : EmployeeValidator.validateEmpNo(request.empNo());
        EmployeeValidator.requireText(request.name(), "姓名");
        if (inputEmpNo != null && repository.existsEmpNo(inputEmpNo, null)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "工号已存在：" + inputEmpNo);
        }

        Employee employee = new Employee();
        // 人员编号全局递增（与工号无关），避免不同工号算出同一个编号撞唯一键
        employee.setPersonNo(String.format("E%06d", repository.nextPersonSeq()));
        employee.setEmpNo(inputEmpNo != null ? inputEmpNo : employee.getPersonNo());
        employee.setName(request.name().trim());
        requireDept(request.deptId());
        employee.setDeptId(request.deptId());
        employee.setLeaderId(request.leaderId());
        employee.setTitle(trimToNull(request.title()));
        List<String> plates = resolvePlates(request, null);
        employee.setPlateNo(plates.isEmpty() ? null : plates.get(0));
        employee.setValidFrom(request.validFrom());
        employee.setValidTo(request.validTo());
        employee.setRemark(trimToNull(request.remark()));
        employee.setStatus(Employee.STATUS_ACTIVE);
        employee.setFaceStatus(Employee.FACE_NONE);
        applySensitiveFields(employee, request.phone(), request.idCard(), null);

        long id;
        for (int attempt = 0; ; attempt++) {
            try {
                id = repository.insert(employee);
                break;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // 唯一键冲突要分情况：手机号/证件号/工号撞了重试也没用，直接把原因说清楚
                String reason = duplicateReason(e);
                if (reason != null) {
                    throw new BusinessException(ErrorCode.PARAM_INVALID, reason);
                }
                // 并发建档抢到同一个编号：重新取号再试（最多 3 次）
                if (attempt >= 2) {
                    throw e;
                }
                employee.setPersonNo(String.format("E%06d", repository.nextPersonSeq()));
                if (inputEmpNo == null) {
                    employee.setEmpNo(employee.getPersonNo());
                }
            }
        }
        employee.setId(id);
        repository.replacePlateNos(id, plates);
        log.info("新增员工 personNo={} plates={} operator={}", employee.getPersonNo(), plates, operatorId);
        return employee;
    }

    @Transactional
    public Employee update(Long id, EmployeeRequest request, Long operatorId) {
        Employee employee = get(id);
        EmployeeValidator.requireText(request.name(), "姓名");
        employee.setName(request.name().trim());
        requireDept(request.deptId());
        employee.setDeptId(request.deptId());
        employee.setLeaderId(request.leaderId());
        employee.setTitle(trimToNull(request.title()));
        List<String> plates = resolvePlates(request, id);
        employee.setPlateNo(plates.isEmpty() ? null : plates.get(0));
        employee.setValidFrom(request.validFrom());
        employee.setValidTo(request.validTo());
        employee.setRemark(trimToNull(request.remark()));

        // 手机号/证件号：传空表示不改
        applySensitiveFields(employee, request.phone(), request.idCard(), id);
        repository.update(employee);
        repository.replacePlateNos(id, plates);
        log.info("编辑员工 id={} plates={} operator={}", id, plates, operatorId);
        return employee;
    }

    /** 停用：不再下发、不再可通行（BR-E-007）。 */
    @Transactional
    public Employee stop(Long id, Long operatorId) {
        Employee employee = get(id);
        repository.updateStatus(id, Employee.STATUS_DISABLED);
        employee.setStatus(Employee.STATUS_DISABLED);
        log.info("停用员工 id={} empNo={} operator={}", id, employee.getEmpNo(), operatorId);
        return employee;
    }

    /**
     * 恢复在职：把状态改回在职，授权与设备名单由调用方重新下发。
     *
     * <p>停用会撤销授权并把该人从设备删除，恢复等价于「重新新增一遍」——
     * {@code EmployeeDispatchService.sync} 会把已撤销的授权重新置为生效并重新推名单。
     */
    public Employee enable(Long id, Long operatorId) {
        Employee employee = get(id);
        if (employee.getStatus() == Employee.STATUS_ACTIVE) {
            return employee;
        }
        repository.updateStatus(id, Employee.STATUS_ACTIVE);
        employee.setStatus(Employee.STATUS_ACTIVE);
        log.info("恢复在职 id={} empNo={} operator={}", id, employee.getEmpNo(), operatorId);
        return employee;
    }

    /**
     * 物理删除（整改第 7 项）：删除后不可恢复，甲方确认不保留删除前备份。
     *
     * <p>授权与设备名单必须先由调用方撤销（{@link com.fangke.visitor.employee.web.EmployeeController}），
     * 这里只清档案、照片（含对象存储文件）与指向该员工的引用。
     */
    @Transactional
    public void purge(Long id, Long operatorId) {
        Employee employee = getIncludingDeleted(id);
        if (employee.getDeletedAt() == null) {
            // 只允许从「删除历史」里彻底删除：在职员工的详情接口查不到软删记录，
            // 直接走这里会把在职档案连照片一起抹掉，等于绕过停用/撤销授权的流程。
            throw new BusinessException(ErrorCode.STATUS_NOT_ALLOWED,
                    "「" + employee.getName() + "」还在「在职名单」里，请先删除（进「删除历史」）再彻底删除");
        }
        for (EmployeeFace face : faceRepository.listByEmployee(id)) {
            if (face.ossKey() != null) {
                storage.deleteObject(face.ossKey());
            }
            if (face.ossKeyStd() != null) {
                storage.deleteObject(face.ossKeyStd());
            }
        }
        repository.hardDelete(id);
        log.info("物理删除员工 id={} name={} operator={}", id, employee.getName(), operatorId);
    }

    public Employee get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "员工不存在：" + id));
    }

    public PageResult<EmployeeView> list(String keyword, Integer status, int page, int size) {
        return list(keyword, status, null, page, size);
    }

    /** 删除历史列表（已软删除的员工）。 */
    public PageResult<EmployeeView> listDeleted(String keyword, Long deptId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        List<Employee> rows = repository.searchDeleted(keyword, deptId,
                (safePage - 1) * safeSize, safeSize);
        long total = repository.countDeleted(keyword, deptId);
        return PageResult.of(total, safePage, safeSize, toViews(rows));
    }

    /**
     * 软删除：只打 deleted_at 标记，档案与照片保留，可在「删除历史」里恢复。
     *
     * <p>与 {@link #purge} 的区别：这是可撤销的删除；彻底删除才会真删。
     */
    @Transactional
    public Employee softDelete(Long id, Long operatorId) {
        Employee employee = get(id);
        if (!repository.softDelete(id)) {
            throw new BusinessException(ErrorCode.STATUS_NOT_ALLOWED, "该员工已删除");
        }
        employee.setDeletedAt(java.time.LocalDateTime.now());
        employee.setStatus(Employee.STATUS_DISABLED);
        log.info("删除员工（可恢复） id={} name={} operator={}", id, employee.getName(), operatorId);
        return employee;
    }

    /**
     * 从删除历史恢复在职：部门和岗位可能已变，允许重新选择（不传则沿用原值）。
     *
     * <p><b>原部门已被删除时不能用原值</b>：此时必须由界面重新指定部门（甲方 2026-12-07 口径），
     * 否则恢复出来的人会挂在一个不存在的部门上。
     */
    @Transactional
    public Employee restore(Long id, Long deptId, String title, Long operatorId) {
        Employee employee = getIncludingDeleted(id);
        if (employee.getDeletedAt() == null) {
            throw new BusinessException(ErrorCode.STATUS_NOT_ALLOWED, "该员工未被删除，无需恢复");
        }
        if (deptId != null) {
            requireDept(deptId);
        } else if (employee.getDeptId() != null
                && deptRepository.findById(employee.getDeptId()).isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING,
                    "「" + employee.getName() + "」原部门已不存在，请重新指定部门后再恢复");
        }
        if (!repository.restore(id, deptId, trimToNull(title))) {
            throw new BusinessException(ErrorCode.STATUS_NOT_ALLOWED, "恢复失败，请刷新后重试");
        }
        Employee restored = get(id);
        ensurePlates(id, restored.getPlateNo());
        log.info("恢复在职 id={} name={} dept={} title={} operator={}",
                id, restored.getName(), restored.getDeptId(), restored.getTitle(), operatorId);
        return restored;
    }

    /** 按 id 查（包含已删除），删除历史的恢复/彻底删除用。 */
    public Employee getIncludingDeleted(Long id) {
        return repository.findByIdIncludingDeleted(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "员工不存在：" + id));
    }

    /**
     * 列表/详情返回体：**带明文手机号与身份证号**（2026-12-07 甲方要求管理端直接显示明文，
     * 不再脱敏、也不再用「留空表示不修改」的交互），并带上该员工的全部车牌（一人多车）。
     */
    public EmployeeView toView(Employee e) {
        List<String> plates = e.getId() == null ? List.of() : repository.findPlateNos(e.getId());
        return toView(e, plates);
    }

    private EmployeeView toView(Employee e, List<String> plates) {
        return EmployeeView.of(e, plainOf(e.getPhoneEnc()), plainOf(e.getIdCardEnc()), plates);
    }

    /** 一次查完这一页员工的车牌，避免逐行 N+1。 */
    private List<EmployeeView> toViews(List<Employee> rows) {
        Map<Long, List<String>> plates = repository.findPlateNosByEmployeeIds(
                rows.stream().map(Employee::getId).filter(java.util.Objects::nonNull).toList());
        return rows.stream()
                .map(e -> toView(e, plates.getOrDefault(e.getId(), List.of())))
                .toList();
    }

    /** 单个员工详情（含明文）。 */
    public EmployeeView view(Long id) {
        return toView(get(id));
    }

    /** 有部门筛选时按部门过滤（管理端员工管理页面）。 */
    public PageResult<EmployeeView> list(String keyword, Integer status, Long deptId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<Employee> rows = repository.search(keyword, status, deptId, (safePage - 1) * safeSize, safeSize);
        long total = repository.count(keyword, status, deptId);
        return PageResult.of(total, safePage, safeSize, toViews(rows));
    }

    /* ---------------- 照片 ---------------- */

    /**
     * 绑定照片：校验 → 压缩 → 上传对象存储 → 落库 → 标记已上传。
     *
     * @param rawKey 前端直传后的 key；为空则服务端把原图也上传一份
     */
    @Transactional
    public EmployeeFace bindFace(Long id, String rawKey, byte[] data, Long operatorId) {
        Employee employee = get(id);
        PhotoValidator.Prepared prepared = photoValidator.prepare(data);
        PhotoValidator.Info info = prepared.info();
        byte[] upload = prepared.data();
        byte[] compressed = photoValidator.compressForDevice(upload);
        String sha = sha256(upload);
        String datePath = DATE_PATH.format(LocalDate.now());

        String stdKey = "emp-face-std/" + id + "/" + datePath + "/" + sha.substring(0, 16) + ".jpg";
        storage.putObject(stdKey, compressed, "image/jpeg");

        String ossKey = rawKey;
        if (ossKey == null || ossKey.isBlank()) {
            ossKey = "emp-face/" + id + "/" + datePath + "/" + sha.substring(0, 16) + ".jpg";
            storage.putObject(ossKey, upload, "image/jpeg");
        }

        faceRepository.deactivateOthers(id);
        EmployeeFace face = new EmployeeFace(null, id, ossKey, stdKey,
                info.width(), info.height(), info.sizeBytes(), sha, true, operatorId, null);
        long faceId = faceRepository.insert(face);
        repository.updateFaceStatus(id, Employee.FACE_UPLOADED);
        log.info("员工照片绑定 employeeId={} empNo={} faceId={} {}×{} {}KB→{}KB",
                id, employee.getEmpNo(), faceId, info.width(), info.height(),
                info.sizeBytes() / 1024, compressed.length / 1024);
        return new EmployeeFace(faceId, id, ossKey, stdKey, info.width(), info.height(),
                info.sizeBytes(), sha, true, operatorId, null);
    }

    public List<EmployeeFace> faceHistory(Long id) {
        get(id);
        return faceRepository.listByEmployee(id);
    }

    /**
     * 员工名单导出（含人脸照片、手机号与身份证号明文）。
     *
     * <p>按甲方要求导出不脱敏：手机号/身份证号从库里解密后写入明文，照片取「当前生效」的
     * 下发件（压缩版）嵌进单元格。数据敏感，接口仅管理员可用并写审计。
     */
    public void exportWithPhotos(jakarta.servlet.http.HttpServletResponse response, Long operatorId)
            throws java.io.IOException {
        exportWithPhotos(response, operatorId, null);
    }

    /** 导出指定员工（勾选导出）；ids 为空则导出全部。 */
    public void exportWithPhotos(jakarta.servlet.http.HttpServletResponse response, Long operatorId,
                                 List<Long> ids) throws java.io.IOException {
        List<Employee> employees = (ids == null || ids.isEmpty())
                ? repository.search(null, null, 0, 10000)
                : ids.stream().distinct()
                        .map(repository::findByIdIncludingDeleted)
                        .flatMap(java.util.Optional::stream).toList();
        String fileName = "employee-" + LocalDate.now() + ".xlsx";
        Map<Long, List<String>> platesByEmployee = repository.findPlateNosByEmployeeIds(
                employees.stream().map(Employee::getId).toList());
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook =
                     new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            org.apache.poi.ss.usermodel.Sheet sheet = workbook.createSheet("员工");
            org.apache.poi.ss.usermodel.CellStyle headStyle = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font bold = workbook.createFont();
            bold.setBold(true);
            headStyle.setFont(bold);

            String[] headers = {"姓名", "部门", "岗位", "手机号", "身份证号", "车牌号", "有效期", "状态", "照片"};
            org.apache.poi.ss.usermodel.Row head = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                org.apache.poi.ss.usermodel.Cell cell = head.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headStyle);
                sheet.setColumnWidth(i, i == 8 ? 16 * 256 : 18 * 256);
            }

            int rowIndex = 1;
            int withPhoto = 0;
            for (Employee e : employees) {
                org.apache.poi.ss.usermodel.Row row = sheet.createRow(rowIndex);
                row.setHeightInPoints(48);
                row.createCell(0).setCellValue(e.getName());
                row.createCell(1).setCellValue(e.getDeptName() == null ? "" : e.getDeptName());
                row.createCell(2).setCellValue(e.getTitle() == null ? "" : e.getTitle());
                row.createCell(3).setCellValue(plainOf(e.getPhoneEnc()));
                row.createCell(4).setCellValue(plainOf(e.getIdCardEnc()));
                row.createCell(5).setCellValue(String.join("、",
                        platesByEmployee.getOrDefault(e.getId(),
                                e.getPlateNo() == null ? List.of() : List.of(e.getPlateNo()))));
                row.createCell(6).setCellValue(validRangeOf(e));
                row.createCell(7).setCellValue(statusTextOf(e.getStatus()));

                if (insertPhoto(workbook, sheet, e.getId(), rowIndex)) {
                    withPhoto++;
                }
                rowIndex++;
            }

            String encoded = java.net.URLEncoder.encode(fileName, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("+", "%20");
            response.setContentType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setHeader("Content-Disposition",
                    "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + encoded);
            workbook.write(response.getOutputStream());
            response.flushBuffer();
            log.info("导出员工名单 employees={} 含照片={} operator={}", employees.size(), withPhoto, operatorId);
        }
    }

    /** 把当前生效的人脸照片嵌进该行第 9 列；没有照片或存储不可用时返回 false。 */
    private boolean insertPhoto(org.apache.poi.xssf.usermodel.XSSFWorkbook workbook,
                                org.apache.poi.ss.usermodel.Sheet sheet, Long employeeId, int rowIndex) {
        if (employeeId == null || !storage.configured()) {
            return false;
        }
        var face = faceRepository.findCurrent(employeeId).orElse(null);
        if (face == null) {
            return false;
        }
        String key = face.ossKeyStd() != null && !face.ossKeyStd().isBlank()
                ? face.ossKeyStd() : face.ossKey();
        if (key == null || key.isBlank()) {
            return false;
        }
        try {
            byte[] image = storage.getObject(key);
            int pictureIdx = workbook.addPicture(image, org.apache.poi.ss.usermodel.Workbook.PICTURE_TYPE_JPEG);
            var drawing = sheet.createDrawingPatriarch();
            var anchor = workbook.getCreationHelper().createClientAnchor();
            anchor.setCol1(8);
            anchor.setRow1(rowIndex);
            anchor.setCol2(9);
            anchor.setRow2(rowIndex + 1);
            anchor.setAnchorType(
                    org.apache.poi.ss.usermodel.ClientAnchor.AnchorType.MOVE_AND_RESIZE);
            drawing.createPicture(anchor, pictureIdx);
            return true;
        } catch (Exception ex) {
            log.warn("导出员工照片失败 employeeId={}：{}", employeeId, ex.getMessage());
            return false;
        }
    }

    private String plainOf(byte[] encrypted) {
        if (encrypted == null || encrypted.length == 0) {
            return "";
        }
        try {
            return crypto.decrypt(encrypted);
        } catch (Exception e) {
            return "";
        }
    }

    private static String validRangeOf(Employee e) {
        if (e.getValidFrom() == null && e.getValidTo() == null) {
            return "";
        }
        return (e.getValidFrom() == null ? "" : DATE.format(e.getValidFrom()))
                + "~" + (e.getValidTo() == null ? "" : DATE.format(e.getValidTo()));
    }

    private static String statusTextOf(int status) {
        return switch (status) {
            case Employee.STATUS_ACTIVE -> "在职";
            case Employee.STATUS_PENDING_REVIEW -> "待复核";
            case Employee.STATUS_DISABLED -> "停用";
            default -> "未知";
        };
    }

    /** 前端直传预签名（docs/11 §5.2）。 */
    public Map<String, Object> presignUpload(Long employeeId, String fileName) {
        get(employeeId);
        String datePath = DATE_PATH.format(LocalDate.now());
        String key = "emp-face/" + employeeId + "/" + datePath + "/" + java.util.UUID.randomUUID() + ".jpg";
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ossKey", key);
        result.put("uploadUrl", storage.presignPut(key, "image/jpeg", null));
        result.put("expireSeconds", 300);
        result.put("fileName", fileName == null ? "" : fileName);
        return result;
    }

    /* ---------------- Excel 导入 ---------------- */

    /**
     * 模板列（第 1 行为表头）：
     * 工号（可留空） | 姓名 | 部门分类（名称，兼容旧模板的部门编码） | 职务 | 手机号 | 身份证号 | 有效期起 | 有效期止 | 备注 | 车牌号
     */
    public ImportResult importExcel(InputStream in, Long operatorId) {
        List<ImportResult.RowError> errors = new ArrayList<>();
        long total = 0;
        long success = 0;
        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null || isBlankRow(row, formatter)) {
                    continue;
                }
                total++;
                try {
                    String deptText = cell(row, 2, formatter);
                    Long deptId = deptRepository.findIdByCode(deptText);
                    if (deptId == null) {
                        // 第 3 列现在填「部门分类」名称；旧模板里填部门编码仍然兼容
                        deptId = deptRepository.findIdByName(deptText);
                    }
                    if (deptText != null && !deptText.isBlank() && deptId == null) {
                        throw new BusinessException(ErrorCode.PARAM_INVALID, "部门不存在：" + deptText);
                    }
                    String plateCell = cell(row, 9, formatter);
                    create(new EmployeeRequest(
                            cell(row, 0, formatter),
                            cell(row, 1, formatter),
                            deptId,
                            null,
                            cell(row, 3, formatter),
                            cell(row, 4, formatter),
                            cell(row, 5, formatter),
                            parseDate(cell(row, 6, formatter)),
                            parseDate(cell(row, 7, formatter)),
                            cell(row, 8, formatter),
                            plateCell,
                            splitPlates(plateCell)), operatorId);
                    success++;
                } catch (BusinessException e) {
                    errors.add(new ImportResult.RowError(r + 1, e.getMessage()));
                } catch (Exception e) {
                    errors.add(new ImportResult.RowError(r + 1, "解析失败：" + e.getMessage()));
                }
            }
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "Excel 解析失败：" + e.getMessage());
        }
        log.info("员工批量导入 total={} success={} failed={}", total, success, errors.size());
        return ImportResult.of(total, success, errors);
    }

    /* ---------------- 内部 ---------------- */

    private void applySensitiveFields(Employee employee, String phone, String idCard, Long excludeId) {
        if (phone != null && !phone.isBlank()) {
            String normalized = EmployeeValidator.validatePhone(phone);
            String hmac = crypto.hmac(normalized);
            requireUnique("手机号", repository.existsPhoneHmac(hmac, excludeId),
                    () -> repository.findByPhoneHmacIncludingDeleted(hmac), excludeId);
            employee.setPhoneEnc(crypto.encrypt(normalized));
            employee.setPhoneHmac(hmac);
            employee.setPhoneMask(CryptoService.maskPhone(normalized));
        }
        if (idCard != null && !idCard.isBlank()) {
            String normalized = EmployeeValidator.validateIdCard(idCard);
            String hmac = crypto.hmac(normalized);
            requireUnique("身份证号", repository.existsIdCardHmac(hmac, excludeId),
                    () -> repository.findByIdCardHmacIncludingDeleted(hmac), excludeId);
            employee.setIdCardEnc(crypto.encrypt(normalized));
            employee.setIdCardHmac(hmac);
            employee.setIdCardMask(CryptoService.maskIdCard(normalized));
        }
    }

    /**
     * 手机号/证件号唯一性校验：把「被谁占用、在在职还是删除历史里」讲清楚。     *
     * <p>`uk_phone_hmac` / `uk_id_card_hmac` 是**全局**唯一索引，软删除的档案也占着坑；
     * 以前只查在职（`deleted_at IS NULL`），撞上删除历史里的记录就直接落库失败，
     * 前端只看到「提交的数据不符合要求（重复或格式错误）」。
     */
    /**
     * 把数据库唯一键冲突翻译成人话。
     *
     * <p>返回 {@code null} 表示「不是手机号/证件号/工号的冲突」，交给调用方按编号冲突重试
     * （`uk_person_no` 是并发取号的正常竞争，重取一次就好）。
     */
    private static String duplicateReason(org.springframework.dao.DuplicateKeyException e) {
        String root = e.getMostSpecificCause().getMessage();
        if (root == null || root.isBlank()) {
            return null;
        }
        String lower = root.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("id_card")) {
            return "身份证号已存在：该证件号已被在职员工或「删除历史」里的档案占用，请核对后重试";
        }
        if (lower.contains("phone")) {
            return "手机号已存在：该手机号已被在职员工或「删除历史」里的档案占用，请核对后重试";
        }
        if (lower.contains("emp_no")) {
            return "工号已存在：请换一个工号，或留空由系统生成";
        }
        return null;
    }

    private void requireUnique(String label, boolean takenByActive,
                               java.util.function.Supplier<Optional<Employee>> anyOwner, Long excludeId) {
        if (!takenByActive) {
            Optional<Employee> deleted = anyOwner.get()
                    .filter(e -> !java.util.Objects.equals(e.getId(), excludeId));
            if (deleted.isPresent()) {
                Employee owner = deleted.get();
                throw new BusinessException(ErrorCode.PARAM_INVALID,
                        label + "已被「删除历史」里的「" + owner.getName() + "」使用（人员编号 "
                                + owner.getPersonNo() + "），请先恢复或彻底删除该档案后再建档");
            }
            return;
        }
        String who = anyOwner.get()
                .filter(e -> !java.util.Objects.equals(e.getId(), excludeId))
                .map(Employee::getName)
                .orElse(null);
        throw new BusinessException(ErrorCode.PARAM_INVALID,
                who == null ? label + "已被其他员工使用" : label + "已被「" + who + "」使用");
    }


    private String cell(Row row, int index, DataFormatter formatter) {
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value = formatter.formatCellValue(cell);
        return value == null ? null : value.trim();
    }

    private boolean isBlankRow(Row row, DataFormatter formatter) {
        for (int i = 0; i < 9; i++) {
            String v = cell(row, i, formatter);
            if (v != null && !v.isBlank()) {
                return false;
            }
        }
        return true;
    }

    private LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.trim().replace('/', '-');
        try {
            return LocalDate.parse(normalized, DATE);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "日期格式应为 yyyy-MM-dd：" + text);
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * Excel 里的车牌列支持多个：用「、」「，」「,」或空格分隔（导出时就是「、」）。
     *
     * <p>一人多车（2026-12-11）后这个格式既能按旧模板单车填，也能一行填多辆。
     */
    private static List<String> splitPlates(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> plates = new ArrayList<>();
        for (String part : text.split("[、,，/\\s]+")) {
            String value = part.trim();
            if (!value.isEmpty()) {
                plates.add(value);
            }
        }
        return plates;
    }

    /**
     * 车牌统一成相机口径（大写、去空格）并校验长度。     *
     * <p>否则员工存 {@code 苏a 12345}、相机读到 {@code 苏A12345}，按字符串比对永远匹配不上。
     */
    private static String normalizePlate(String plateNo) {
        String value = PlateNo.normalizeToNull(plateNo);
        if (value != null && value.length() > PlateNo.MAX_LENGTH) {
            throw new BusinessException(ErrorCode.PARAM_TOO_LONG, "车牌号最多 " + PlateNo.MAX_LENGTH + " 个字符");
        }
        return value;
    }

    /**
     * 解析并校验员工的车牌集合（一人多车，2026-12-11）。
     *
     * <p>规则：<br>
     * ① {@code plates} 为空时按 {@code plateNo} 单车处理（兼容旧前端/Excel 导入）；<br>
     * ② 统一成相机口径（大写、去空格、限量长），重复自动去重；<br>
     * ③ **一个车牌只能挂一个员工**——否则车闸识别到这辆车时不知道算谁的通行记录。
     *
     * @param excludeId 编辑时排除自己
     */
    private List<String> resolvePlates(EmployeeRequest request, Long excludeId) {
        List<String> raw = request.plates();
        if (raw == null || raw.isEmpty()) {
            raw = request.plateNo() == null ? List.of() : List.of(request.plateNo());
        }
        java.util.LinkedHashSet<String> plates = new java.util.LinkedHashSet<>();
        for (String item : raw) {
            String plate = normalizePlate(item);
            if (plate != null) {
                plates.add(plate);
            }
        }
        for (String plate : plates) {
            repository.findEmployeeIdByPlateNo(plate)
                    .filter(owner -> !java.util.Objects.equals(owner, excludeId))
                    .ifPresent(owner -> {
                        String name = repository.findByIdIncludingDeleted(owner)
                                .map(Employee::getName).orElse("其他员工");
                        throw new BusinessException(ErrorCode.PARAM_INVALID,
                                "车牌 " + plate + " 已绑定「" + name + "」，一辆车只能挂一个人");
                    });
        }
        return new ArrayList<>(plates);
    }

    /**
     * 恢复在职/迁移兜底：把主车牌补进 {@code employee_plate}（该员工还没有任何车牌记录时）。
     *
     * <p>软删除期间车牌行保留，所以正常恢复不需要补；只有「迁移前就在 employee.plate_no 上」的
     * 历史档案会走到这里。
     */
    private void ensurePlates(Long employeeId, String plateNo) {
        if (employeeId == null || plateNo == null || plateNo.isBlank()) {
            return;
        }
        if (!repository.findPlateNos(employeeId).isEmpty()) {
            return;
        }
        repository.replacePlateNos(employeeId, List.of(plateNo));
    }

    /** 部门必须存在，否则员工会挂到一个已删除/不存在的部门上。 */
    private void requireDept(Long deptId) {
        if (deptId != null && deptRepository.findById(deptId).isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "部门不存在：" + deptId);
        }
    }

    private String sha256(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "照片摘要计算失败");
        }
    }
}
