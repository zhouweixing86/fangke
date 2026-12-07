package com.fangke.visitor.approval.repository;

import com.fangke.visitor.approval.model.ApprovalCc;
import com.fangke.visitor.approval.model.ApprovalNode;
import com.fangke.visitor.approval.model.ApprovalTemplate;

import java.util.List;
import java.util.Optional;

/**
 * 审批模板仓储（V24）：模板 + 节点 + 抄送。
 *
 * <p>节点按 {@code seq} **原地更新**（保留 id），只删掉本次没提交的尾部节点；
 * 这样历史任务的 {@code node_id} 不会因为改配置而全部失效。
 */
public interface ApprovalTemplateRepository {

    List<ApprovalTemplate> list();

    Optional<ApprovalTemplate> findById(Long id);

    /** 当前生效的全局模板（多套时取 id 最小的一套，避免歧义）。 */
    Optional<ApprovalTemplate> findEnabledGlobal();

    /**
     * 按部门取启用模板（整改第 2 项）：部门专属优先，没有则回退全单位 GLOBAL。
     *
     * <p>默认直接回退 GLOBAL，测试替身只实现关心的方法即可。
     */
    default Optional<ApprovalTemplate> findEnabledForDept(Long deptId) {
        return findEnabledGlobal();
    }

    /** 模板归属部门；{@code null} 表示全单位兜底模板。 */
    default Long deptIdOf(Long templateId) {
        return null;
    }

    /** 设置模板归属部门（{@code null} = 恢复全单位）。 */
    default void saveDept(Long templateId, Long deptId) {
    }

    /**
     * 模板 → 部门范围（整改第 2 项，管理端列表展示用）。
     *
     * @param deptId   null 表示全单位兜底模板
     * @param deptName 部门名；deptId 为 null 时为「全单位」
     */
    record TemplateDept(Long templateId, Long deptId, String deptName) {
    }

    /** 默认空列表，测试替身可忽略。 */
    default List<TemplateDept> deptScopes() {
        return List.of();
    }

    /** 单个模板的部门范围。 */
    default TemplateDept deptScopeOf(Long templateId) {
        return null;
    }

    Optional<ApprovalNode> findNode(Long nodeId);

    /** 新建模板，返回主键。 */
    long create(String templateName, String scope, boolean enabled, String remark);

    void updateMeta(Long id, String templateName, boolean enabled, String remark);

    /** 按 seq 原地更新节点，删除本次未提交的节点。 */
    void replaceNodes(Long templateId, List<ApprovalNode> nodes);

    Long nodeIdOf(Long templateId, int seq);

    /** 抄送配置整体替换（量很小，直接删了重插）。 */
    void replaceCcs(Long templateId, List<ApprovalCc> ccs);

    void delete(Long id);
}
