package com.fangke.visitor.wxbind.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 部门二维码（整改第 11 项）：替代原 {@code wx_role_qr} 的 6 张角色码。
 *
 * <p>一个部门一张码，扫码即绑定「该部门审批身份」；不设有效期，靠后台「解除身份」/
 * 「重新生成二维码」管理（甲方 L3 口径）。
 */
@Repository
public class DeptQrRepository {

    /**
     * @param bindCount 已绑定人数：为 0 时该部门区域的申请无人可批，管理端要能看见
     */
    public record DeptQrRow(Long deptId, String deptName, String token, Integer status,
                            LocalDateTime createdAt, long bindCount, Long qrId) {
    }

    private static final RowMapper<DeptQrRow> MAPPER = (rs, i) -> new DeptQrRow(
            rs.getLong("dept_id"),
            rs.getString("dept_name"),
            rs.getString("token"),
            rs.getObject("status") == null ? null : rs.getInt("status"),
            rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getLong("bind_count"),
            rs.getObject("qr_id") == null ? null : rs.getLong("qr_id"));

    private static final String SELECT = """
            SELECT d.id AS dept_id, d.dept_name, q.token, q.status, q.created_at, q.id AS qr_id,
                   (SELECT COUNT(DISTINCT b.binding_id) FROM wx_binding_dept b
                      JOIN wx_binding w ON w.id = b.binding_id
                     WHERE b.dept_id = d.id)
                       AS bind_count
            FROM dept d
            LEFT JOIN dept_qr q ON q.dept_id = d.id AND q.status = 1
            WHERE d.deleted_at IS NULL
            """;

    private final JdbcTemplate jdbc;

    public DeptQrRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 全部部门 + 各自的二维码与已绑定人数（没生成过码的 dept 也在列表里，token 为空）。 */
    public List<DeptQrRow> list() {
        return jdbc.query(SELECT + " ORDER BY d.sort_no, d.id", MAPPER);
    }

    public Optional<DeptQrRow> findByDeptId(Long deptId) {
        return jdbc.query(SELECT + " AND d.id = ?", MAPPER, deptId).stream().findFirst();
    }

    /** 扫码入口用：按 token 反查是哪张部门码。 */
    public Optional<DeptQrRow> findByToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " AND q.token = ?", MAPPER, token.trim()).stream().findFirst();
    }

    /** 生成／重置该部门的二维码：旧 token 立刻失效（客户端拿旧码扫会解析不到）。 */
    public void upsertToken(Long deptId, String token, Long operatorId) {
        jdbc.update("""
                INSERT INTO dept_qr (dept_id, token, status, created_by) VALUES (?, ?, 1, ?)
                ON DUPLICATE KEY UPDATE token = VALUES(token), status = 1, created_by = VALUES(created_by)
                """, deptId, token, operatorId);
    }

    /** 该微信账号已绑定的部门 id（一人可绑多个，L7 交叉赋予靠这个）。 */
    public List<Long> findDeptIdsByBinding(Long bindingId) {
        return jdbc.query("SELECT dept_id FROM wx_binding_dept WHERE binding_id = ? ORDER BY id",
                (rs, i) -> rs.getLong(1), bindingId);
    }

    /** 绑定部门身份：同一个人重复扫同一部门的码，只更新姓名，不重复插行。 */
    public void bindDept(Long bindingId, Long deptId, String deptName, String bindName, Long sourceQrId) {
        jdbc.update("""
                INSERT INTO wx_binding_dept (binding_id, dept_id, dept_name, bind_name, source_qr)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE dept_name = VALUES(dept_name), bind_name = VALUES(bind_name),
                                        source_qr = VALUES(source_qr)
                """, bindingId, deptId, deptName, bindName, sourceQrId);
    }

    /** 解绑：后台「解除身份」用（甲方 L3）。 */
    public int unbindDept(Long bindingId, Long deptId) {
        return jdbc.update("DELETE FROM wx_binding_dept WHERE binding_id = ? AND dept_id = ?",
                bindingId, deptId);
    }
}
