package com.fangke.visitor.broadcast;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class JdbcBroadcastLogRepository implements BroadcastLogRepository {

    private static final String SELECT = """
            SELECT id, biz_type, direction, person_name, person_no, plate_no, announce_text,
                   status, tts_id, device_ids, error, cost_ms, created_at, finished_at
            FROM broadcast_log
            """;

    private static final RowMapper<BroadcastLog> MAPPER = (rs, i) -> {
        long ttsId = rs.getLong("tts_id");
        Long tts = rs.wasNull() ? null : ttsId;
        int cost = rs.getInt("cost_ms");
        Integer costMs = rs.wasNull() ? null : cost;
        Timestamp finished = rs.getTimestamp("finished_at");
        return new BroadcastLog(
                rs.getLong("id"),
                rs.getInt("biz_type"),
                rs.getInt("direction"),
                rs.getString("person_name"),
                rs.getString("person_no"),
                rs.getString("plate_no"),
                rs.getString("announce_text"),
                rs.getInt("status"),
                tts,
                rs.getString("device_ids"),
                rs.getString("error"),
                costMs,
                rs.getTimestamp("created_at").toLocalDateTime(),
                finished == null ? null : finished.toLocalDateTime());
    };

    private final JdbcTemplate jdbc;

    public JdbcBroadcastLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long insertPending(BroadcastLog log) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO broadcast_log (biz_type, direction, person_name, person_no, plate_no,
                        announce_text, status, tts_id, device_ids)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, log.bizType());
            ps.setInt(2, log.direction());
            ps.setString(3, cut(log.personName(), 64));
            ps.setString(4, cut(log.personNo(), 20));
            ps.setString(5, cut(log.plateNo(), 16));
            ps.setString(6, cut(log.announceText(), 200));
            ps.setInt(7, log.status());
            if (log.ttsId() == null) {
                ps.setNull(8, Types.BIGINT);
            } else {
                ps.setLong(8, log.ttsId());
            }
            ps.setString(9, cut(log.deviceIds(), 128));
            return ps;
        }, keys);
        Number key = keys.getKey();
        return key == null ? 0L : key.longValue();
    }

    @Override
    public void finish(long id, int status, Long ttsId, String deviceIds, String error, Integer costMs) {
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    UPDATE broadcast_log
                    SET status = ?, tts_id = COALESCE(?, tts_id), device_ids = COALESCE(?, device_ids),
                        error = ?, cost_ms = ?, finished_at = CURRENT_TIMESTAMP(3)
                    WHERE id = ?
                    """);
            ps.setInt(1, status);
            if (ttsId == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, ttsId);
            }
            ps.setString(3, cut(deviceIds, 128));
            ps.setString(4, cut(error, 255));
            if (costMs == null) {
                ps.setNull(5, Types.INTEGER);
            } else {
                ps.setInt(5, costMs);
            }
            ps.setLong(6, id);
            return ps;
        });
    }

    @Override
    public List<BroadcastLog> list(LocalDate date, int limit) {
        int size = Math.min(Math.max(limit, 1), 500);
        if (date == null) {
            return jdbc.query(SELECT + " ORDER BY id DESC LIMIT ?", MAPPER, size);
        }
        return jdbc.query(SELECT + " WHERE created_at >= ? AND created_at < ? ORDER BY id DESC LIMIT ?",
                MAPPER, Timestamp.valueOf(date.atStartOfDay()),
                Timestamp.valueOf(date.plusDays(1).atStartOfDay()), size);
    }

    @Override
    public BroadcastLog findById(long id) {
        List<BroadcastLog> rows = jdbc.query(SELECT + " WHERE id = ?", MAPPER, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public Map<Integer, Integer> stats(LocalDate date) {
        LocalDate day = date == null ? LocalDate.now() : date;
        Map<Integer, Integer> result = new LinkedHashMap<>();
        jdbc.query("SELECT status, COUNT(*) AS total FROM broadcast_log "
                        + "WHERE created_at >= ? AND created_at < ? GROUP BY status",
                rs -> {
                    result.put(rs.getInt("status"), rs.getInt("total"));
                },
                Timestamp.valueOf(day.atStartOfDay()), Timestamp.valueOf(day.plusDays(1).atStartOfDay()));
        return result;
    }

    private static String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
