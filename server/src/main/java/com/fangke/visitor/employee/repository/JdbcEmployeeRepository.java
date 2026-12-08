package com.fangke.visitor.employee.repository;

import com.fangke.visitor.employee.model.Employee;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcEmployeeRepository implements EmployeeRepository {

    private static final String SELECT = """
            SELECT e.id, e.person_no, e.emp_no, e.name, e.dept_id, d.dept_name, e.leader_id, e.title,
                   e.phone_enc, e.phone_hmac, e.phone_mask, e.id_card_enc, e.id_card_hmac, e.id_card_mask,
                   e.status, e.valid_from, e.valid_to, e.face_status, e.remark, e.plate_no,
                   e.created_at, e.updated_at, e.deleted_at
            FROM employee e
            LEFT JOIN dept d ON d.id = e.dept_id
            """;

    private static final RowMapper<Employee> MAPPER = new RowMapper<>() {
        @Override
        public Employee mapRow(ResultSet rs, int rowNum) throws SQLException {
            Employee e = new Employee();
            e.setId(rs.getLong("id"));
            e.setPersonNo(rs.getString("person_no"));
            e.setEmpNo(rs.getString("emp_no"));
            e.setName(rs.getString("name"));
            long deptId = rs.getLong("dept_id");
            e.setDeptId(rs.wasNull() ? null : deptId);
            e.setDeptName(rs.getString("dept_name"));
            long leaderId = rs.getLong("leader_id");
            e.setLeaderId(rs.wasNull() ? null : leaderId);
            e.setTitle(rs.getString("title"));
            e.setPhoneEnc(rs.getBytes("phone_enc"));
            e.setPhoneHmac(rs.getString("phone_hmac"));
            e.setPhoneMask(rs.getString("phone_mask"));
            e.setIdCardEnc(rs.getBytes("id_card_enc"));
            e.setIdCardHmac(rs.getString("id_card_hmac"));
            e.setIdCardMask(rs.getString("id_card_mask"));
            e.setStatus(rs.getInt("status"));
            Date from = rs.getDate("valid_from");
            e.setValidFrom(from == null ? null : from.toLocalDate());
            Date to = rs.getDate("valid_to");
            e.setValidTo(to == null ? null : to.toLocalDate());
            e.setFaceStatus(rs.getInt("face_status"));
            e.setRemark(rs.getString("remark"));
            e.setPlateNo(rs.getString("plate_no"));
            if (rs.getTimestamp("created_at") != null) {
                e.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
            }
            if (rs.getTimestamp("updated_at") != null) {
                e.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
            }
            if (rs.getTimestamp("deleted_at") != null) {
                e.setDeletedAt(rs.getTimestamp("deleted_at").toLocalDateTime());
            }
            return e;
        }
    };

    private final JdbcTemplate jdbc;

    public JdbcEmployeeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long nextPersonSeq() {
        Long max = jdbc.queryForObject(
                "SELECT COALESCE(MAX(CAST(SUBSTRING(person_no, 2) AS UNSIGNED)), 0) FROM employee "
                        + "WHERE person_no REGEXP '^E[0-9]+$'", Long.class);
        return (max == null ? 0L : max) + 1L;
    }

    @Override
    public long insert(Employee e) {        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO employee (person_no, emp_no, name, dept_id, leader_id, title,
                        phone_enc, phone_hmac, phone_mask, id_card_enc, id_card_hmac, id_card_mask,
                        status, valid_from, valid_to, face_status, remark, plate_no)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            int i = 1;
            ps.setString(i++, e.getPersonNo());
            ps.setString(i++, e.getEmpNo());
            ps.setString(i++, e.getName());
            setNullableLong(ps, i++, e.getDeptId());
            setNullableLong(ps, i++, e.getLeaderId());
            ps.setString(i++, e.getTitle());
            setNullableBytes(ps, i++, e.getPhoneEnc());
            ps.setString(i++, e.getPhoneHmac());
            ps.setString(i++, e.getPhoneMask());
            setNullableBytes(ps, i++, e.getIdCardEnc());
            ps.setString(i++, e.getIdCardHmac());
            ps.setString(i++, e.getIdCardMask());
            ps.setInt(i++, e.getStatus());
            setNullableDate(ps, i++, e.getValidFrom());
            setNullableDate(ps, i++, e.getValidTo());
            ps.setInt(i++, e.getFaceStatus());
            ps.setString(i++, e.getRemark());
            ps.setString(i, e.getPlateNo());
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("员工写入未返回主键");
        }
        return key.longValue();
    }

    @Override
    public void update(Employee e) {
        jdbc.update("""
                        UPDATE employee SET name = ?, dept_id = ?, leader_id = ?, title = ?,
                            phone_enc = ?, phone_hmac = ?, phone_mask = ?,
                            id_card_enc = ?, id_card_hmac = ?, id_card_mask = ?,
                            status = ?, valid_from = ?, valid_to = ?, remark = ?, plate_no = ?
                        WHERE id = ?
                        """,
                e.getName(), e.getDeptId(), e.getLeaderId(), e.getTitle(),
                e.getPhoneEnc(), e.getPhoneHmac(), e.getPhoneMask(),
                e.getIdCardEnc(), e.getIdCardHmac(), e.getIdCardMask(),
                e.getStatus(), e.getValidFrom(), e.getValidTo(), e.getRemark(), e.getPlateNo(),
                e.getId());
    }

    @Override
    public Optional<Employee> findById(Long id) {
        return jdbc.query(SELECT + " WHERE e.id = ? AND e.deleted_at IS NULL", MAPPER, id)
                .stream().findFirst();
    }

    @Override
    public Optional<Employee> findByEmpNo(String empNo) {
        return jdbc.query(SELECT + " WHERE e.emp_no = ? AND e.deleted_at IS NULL", MAPPER, empNo)
                .stream().findFirst();
    }

    /** 停用的员工也要能查到：删除设备名单时档案还在，只是状态变了。 */
    @Override
    public Optional<Employee> findByPersonNo(String personNo) {
        if (personNo == null || personNo.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.person_no = ? AND e.deleted_at IS NULL", MAPPER, personNo)
                .stream().findFirst();
    }

    @Override
    public Optional<Employee> findByPhoneHmac(String phoneHmac) {
        if (phoneHmac == null) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.phone_hmac = ? AND e.deleted_at IS NULL AND e.status = 1", MAPPER, phoneHmac)
                .stream().findFirst();
    }

    @Override
    public Optional<Employee> findByPhoneHmacAnyStatus(String phoneHmac) {
        if (phoneHmac == null) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.phone_hmac = ? AND e.deleted_at IS NULL ORDER BY e.id DESC LIMIT 1",
                        MAPPER, phoneHmac)
                .stream().findFirst();
    }

    /** 通行记录解析归属人：停用的员工也要能查到（历史记录还要展示人名）。 */
    @Override
    public Optional<Employee> findByIdCardHmac(String idCardHmac) {
        if (idCardHmac == null || idCardHmac.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.id_card_hmac = ? AND e.deleted_at IS NULL ORDER BY e.id DESC LIMIT 1",
                        MAPPER, idCardHmac)
                .stream().findFirst();
    }

    @Override
    public boolean existsEmpNo(String empNo, Long excludeId) {
        return countWhere("emp_no = ?", empNo, excludeId) > 0;
    }

    /** 撞唯一键时用：手机号（含删除历史）的最后一位占用者。 */
    @Override
    public Optional<Employee> findByPhoneHmacIncludingDeleted(String phoneHmac) {
        if (phoneHmac == null || phoneHmac.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.phone_hmac = ? ORDER BY e.id DESC LIMIT 1", MAPPER, phoneHmac)
                .stream().findFirst();
    }

    /** 撞唯一键时用：证件号（含删除历史）的最后一位占用者。 */
    @Override
    public Optional<Employee> findByIdCardHmacIncludingDeleted(String idCardHmac) {
        if (idCardHmac == null || idCardHmac.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.id_card_hmac = ? ORDER BY e.id DESC LIMIT 1", MAPPER, idCardHmac)
                .stream().findFirst();
    }

    @Override
    public boolean existsPhoneHmac(String phoneHmac, Long excludeId) {
        return countWhere("phone_hmac = ?", phoneHmac, excludeId) > 0;
    }

    @Override
    public boolean existsIdCardHmac(String idCardHmac, Long excludeId) {
        return countWhere("id_card_hmac = ?", idCardHmac, excludeId) > 0;
    }

    private long countWhere(String condition, String value, Long excludeId) {
        String sql = "SELECT COUNT(1) FROM employee WHERE " + condition + " AND deleted_at IS NULL"
                + (excludeId == null ? "" : " AND id <> ?");
        Long count = excludeId == null
                ? jdbc.queryForObject(sql, Long.class, value)
                : jdbc.queryForObject(sql, Long.class, value, excludeId);
        return count == null ? 0 : count;
    }

    @Override
    public List<Employee> search(String keyword, Integer status, int offset, int limit) {
        return search(keyword, status, null, offset, limit);
    }

    @Override
    public List<Employee> search(String keyword, Integer status, Long deptId, int offset, int limit) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(keyword, status, deptId, args);
        args.add(limit);
        args.add(offset);
        // 按姓名拼音排序（gbk 编码的字节序即拼音序），同名再按 id
        return jdbc.query(SELECT + where + " ORDER BY CONVERT(e.name USING gbk), e.id LIMIT ? OFFSET ?",
                MAPPER, args.toArray());
    }

    @Override
    public long count(String keyword, Integer status) {
        return count(keyword, status, null);
    }

    @Override
    public long count(String keyword, Integer status, Long deptId) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(keyword, status, deptId, args);
        Long count = jdbc.queryForObject("SELECT COUNT(1) FROM employee e" + where, Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    private String buildWhere(String keyword, Integer status, Long deptId, List<Object> args) {
        StringBuilder sb = new StringBuilder(" WHERE e.deleted_at IS NULL");
        if (status != null) {
            sb.append(" AND e.status = ?");
            args.add(status);
        }
        if (StringUtils.hasText(keyword)) {
            sb.append(" AND (e.emp_no LIKE ? OR e.person_no LIKE ? OR e.name LIKE ?"
                    + " OR e.phone_mask LIKE ? OR e.id_card_mask LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            for (int i = 0; i < 5; i++) {
                args.add(like);
            }
        }
        if (deptId != null) {
            sb.append(" AND e.dept_id = ?");
            args.add(deptId);
        }
        return sb.toString();
    }

    @Override
    public void updateStatus(Long id, int status) {
        jdbc.update("UPDATE employee SET status = ? WHERE id = ?", status, id);
    }

    /**
     * 物理删除：档案、人脸照片、以及指向该员工的引用一并清理。
     *
     * <p>预约单里的「被访员工」与微信绑定里的员工关联只置空、不删行——历史单据与绑定记录要留着。
     */
    @Override
    public void hardDelete(Long id) {
        jdbc.update("UPDATE appointment SET visit_employee_id = NULL WHERE visit_employee_id = ?", id);
        // 微信绑定里的员工关联只置空、不删行（表名是 wx_binding，wx_role_binding 是历史迁移文件名）
        jdbc.update("UPDATE wx_binding SET employee_id = NULL WHERE employee_id = ?", id);
        jdbc.update("DELETE FROM employee_face WHERE employee_id = ?", id);
        jdbc.update("DELETE FROM employee WHERE id = ?", id);
    }

    /* ---------------- 软删除 / 删除历史（2026-12-04） ---------------- */

    @Override
    public boolean softDelete(Long id) {
        // 状态同时置为停用，避免「删了但仍是有效名单」的歧义
        return jdbc.update("UPDATE employee SET deleted_at = NOW(3), status = 3 "
                + "WHERE id = ? AND deleted_at IS NULL", id) > 0;
    }

    @Override
    public boolean restore(Long id, Long deptId, String title) {
        return jdbc.update("""
                UPDATE employee
                   SET deleted_at = NULL, status = 1,
                       dept_id = COALESCE(?, dept_id),
                       title = COALESCE(?, title)
                 WHERE id = ? AND deleted_at IS NOT NULL
                """, deptId, title, id) > 0;
    }

    @Override
    public Optional<Employee> findByIdIncludingDeleted(Long id) {
        return jdbc.query(SELECT + " WHERE e.id = ?", MAPPER, id).stream().findFirst();
    }

    @Override
    public List<Employee> searchDeleted(String keyword, Long deptId, int offset, int limit) {
        List<Object> args = new ArrayList<>();
        String where = deletedWhere(keyword, deptId, args);
        args.add(limit);
        args.add(offset);
        return jdbc.query(SELECT + where + " ORDER BY e.deleted_at DESC, e.id DESC LIMIT ? OFFSET ?",
                MAPPER, args.toArray());
    }

    @Override
    public long countDeleted(String keyword, Long deptId) {
        List<Object> args = new ArrayList<>();
        String where = deletedWhere(keyword, deptId, args);
        Long count = jdbc.queryForObject("SELECT COUNT(1) FROM employee e" + where, Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    private String deletedWhere(String keyword, Long deptId, List<Object> args) {
        StringBuilder sb = new StringBuilder(" WHERE e.deleted_at IS NOT NULL");
        if (StringUtils.hasText(keyword)) {
            sb.append(" AND (e.person_no LIKE ? OR e.name LIKE ? OR e.phone_mask LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            for (int i = 0; i < 3; i++) {
                args.add(like);
            }
        }
        if (deptId != null) {
            sb.append(" AND e.dept_id = ?");
            args.add(deptId);
        }
        return sb.toString();
    }

    @Override
    public void updateFaceStatus(Long id, int faceStatus) {
        jdbc.update("UPDATE employee SET face_status = ? WHERE id = ?", faceStatus, id);
    }

    @Override
    public List<Employee> findExpiringBefore(LocalDate deadline) {
        return jdbc.query(SELECT + " WHERE e.deleted_at IS NULL AND e.status = 1 "
                + "AND e.valid_to IS NOT NULL AND e.valid_to <= ? ORDER BY e.valid_to", MAPPER, deadline);
    }

    private void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    private void setNullableBytes(PreparedStatement ps, int index, byte[] value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARBINARY);
        } else {
            ps.setBytes(index, value);
        }
    }

    private void setNullableDate(PreparedStatement ps, int index, LocalDate value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.DATE);
        } else {
            ps.setDate(index, Date.valueOf(value));
        }
    }
    @Override
    public Optional<Employee> findActiveByPlateNo(String plateNo) {
        if (plateNo == null || plateNo.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + " WHERE e.plate_no = ? AND e.status = 1 AND e.deleted_at IS NULL "
                                + "ORDER BY e.id DESC LIMIT 1",
                        MAPPER, plateNo.replace(" ", "").trim().toUpperCase())
                .stream().findFirst();
    }

    @Override
    public List<Employee> findActiveWithPlate() {
        return jdbc.query(SELECT + " WHERE e.status = 1 AND e.deleted_at IS NULL "
                + "AND e.plate_no IS NOT NULL AND e.plate_no <> '' ORDER BY e.id", MAPPER);
    }

}
