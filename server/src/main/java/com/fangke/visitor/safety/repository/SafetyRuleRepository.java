package com.fangke.visitor.safety.repository;

import com.fangke.visitor.safety.model.SafetyRule;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 安全作业「十个必须」仓储（V40）。
 *
 * <p>后台整份覆盖保存：先清空再按顺序插入，序号由后端重排（1..N），
 * 避免前端传来的序号重复/跳号。
 */
@Repository
public class SafetyRuleRepository {

    private final JdbcTemplate jdbc;

    public SafetyRuleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<SafetyRule> list() {
        return jdbc.query("SELECT id, sort_no, title FROM safety_rule ORDER BY sort_no, id",
                (rs, i) -> new SafetyRule(rs.getLong("id"), rs.getInt("sort_no"), rs.getString("title")));
    }

    /** 最后修改时间（用于展示「更新日期」）。 */
    public Optional<LocalDateTime> lastUpdatedAt() {
        return jdbc.query("SELECT MAX(updated_at) AS t FROM safety_rule",
                (rs, i) -> {
                    Timestamp t = rs.getTimestamp("t");
                    return t == null ? null : t.toLocalDateTime();
                }).stream().filter(java.util.Objects::nonNull).findFirst();
    }

    public void replaceAll(List<String> titles, Long operatorId) {
        jdbc.update("DELETE FROM safety_rule");
        for (int i = 0; i < titles.size(); i++) {
            final int sortNo = i + 1;
            final String title = titles.get(i);
            var keyHolder = new GeneratedKeyHolder();
            jdbc.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO safety_rule (sort_no, title, updated_by) VALUES (?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS);
                ps.setInt(1, sortNo);
                ps.setString(2, title);
                if (operatorId == null) {
                    ps.setNull(3, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(3, operatorId);
                }
                return ps;
            }, keyHolder);
        }
    }
}
