package com.fangke.visitor.broadcast;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/** 从 appointment_mate 查同行人姓名（按主访客编号 + 当前时段内的预约）。 */
@Component
public class JdbcMateNameProvider implements MateNameProvider {

    /**
     * 只认「当前时段内在有效期内、未被取消/拒绝」的预约：状态 20 待审 ~ 50 已签退。
     *
     * <p>不能用「今天」筛选：申请时长不限制后，一张单可以跨天（如今天 9:00 至后天 17:00），
     * 按当天匹配会导致第二天、第三天的同行人查不到、也不被播报（整改 L13）。
     */
    private static final String SQL = """
            SELECT m.name
            FROM appointment_mate m
            JOIN appointment a ON a.id = m.appointment_id
            JOIN visitor v ON v.id = a.visitor_id
            WHERE v.person_no = ?
              AND m.is_main = 0
              AND m.name IS NOT NULL AND m.name <> ''
              AND a.status BETWEEN 20 AND 50
              AND a.start_time <= ? AND a.end_time >= ?
            GROUP BY m.name
            ORDER BY MIN(m.id)
            """;

    private final JdbcTemplate jdbc;

    public JdbcMateNameProvider(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<String> namesOf(String personNo) {
        if (personNo == null || personNo.isBlank()) {
            return List.of();
        }
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        return jdbc.query(SQL,
                (rs, i) -> rs.getString("name"),
                personNo.trim(),
                now, now);
    }
}
