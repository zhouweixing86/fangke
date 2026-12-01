package com.fangke.visitor.wxbind.service;

import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.wxbind.repository.DeptQrRepository;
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

    public DeptQrService(DeptQrRepository repository) {
        this.repository = repository;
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
}
