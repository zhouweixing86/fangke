package com.fangke.visitor.vehicle.repository;

import com.fangke.visitor.vehicle.model.VehicleEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

@Repository
public class JdbcVehicleEventRepository implements VehicleEventRepository {

    private static final String SELECT = """
            SELECT id, event_uuid, device_sn, gate_id, plate_no, direction, event_time, confidence,
                   matched_type, matched_id, matched_name, person_no, result_status, fail_reason,
                   photo_key, photo_url, raw_json
            FROM vehicle_event
            """;

    private static final RowMapper<VehicleEvent> MAPPER = (rs, i) -> {
        long gateId = rs.getLong("gate_id");
        Long gate = rs.wasNull() ? null : gateId;
        long matchedId = rs.getLong("matched_id");
        Long matched = rs.wasNull() ? null : matchedId;
        int type = rs.getInt("matched_type");
        Integer matchedType = rs.wasNull() ? null : type;
        int confidence = rs.getInt("confidence");
        Integer conf = rs.wasNull() ? null : confidence;
        return new VehicleEvent(
                rs.getLong("id"),
                rs.getString("event_uuid"),
                rs.getString("device_sn"),
                gate,
                rs.getString("plate_no"),
                rs.getInt("direction"),
                rs.getTimestamp("event_time").toLocalDateTime(),
                conf,
                matchedType,
                matched,
                rs.getString("matched_name"),
                rs.getString("person_no"),
                rs.getInt("result_status"),
                rs.getString("fail_reason"),
                rs.getString("photo_key"),
                rs.getString("photo_url"),
                rs.getString("raw_json"));
    };

    private final JdbcTemplate jdbc;

    public JdbcVehicleEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfAbsent(VehicleEvent e) {
        int rows = jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    INSERT IGNORE INTO vehicle_event (event_uuid, device_sn, gate_id, plate_no, direction,
                        event_time, confidence, matched_type, matched_id, matched_name, person_no,
                        result_status, fail_reason, photo_key, photo_url, raw_json)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """);
            ps.setString(1, cut(e.eventUuid(), 80));
            ps.setString(2, cut(e.deviceSn(), 64));
            if (e.gateId() == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, e.gateId());
            }
            // 车牌列 16 字符：脏数据（乱码/超长）宁可截断也不能让整条记录写失败
            ps.setString(4, cut(e.plateNo(), 16));
            ps.setInt(5, e.direction());
            ps.setTimestamp(6, Timestamp.valueOf(e.eventTime()));
            if (e.confidence() == null) {
                ps.setNull(7, Types.INTEGER);
            } else {
                ps.setInt(7, e.confidence());
            }
            if (e.matchedType() == null) {
                ps.setNull(8, Types.TINYINT);
            } else {
                ps.setInt(8, e.matchedType());
            }
            if (e.matchedId() == null) {
                ps.setNull(9, Types.BIGINT);
            } else {
                ps.setLong(9, e.matchedId());
            }
            ps.setString(10, cut(e.matchedName(), 64));
            ps.setString(11, cut(e.personNo(), 20));
            ps.setInt(12, e.resultStatus());
            ps.setString(13, cut(e.failReason(), 255));
            ps.setString(14, cut(e.photoKey(), 255));
            ps.setString(15, cut(e.photoUrl(), 1024));
            ps.setString(16, e.rawJson());
            return ps;
        });
        return rows > 0;
    }

    /** 按列宽截断，避免 STRICT 模式下一条脏数据把整条通行记录顶掉。 */
    static String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    @Override
    public List<VehicleEvent> search(Query query, int offset, int limit) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(query, args);
        args.add(limit);
        args.add(offset);
        return jdbc.query(SELECT + where + " ORDER BY event_time DESC, id DESC LIMIT ? OFFSET ?",
                MAPPER, args.toArray());
    }

    @Override
    public long count(Query query) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(query, args);
        Long count = jdbc.queryForObject("SELECT COUNT(1) FROM vehicle_event " + where, Long.class,
                args.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 拼查询条件（包内可见便于单测）。
     *
     * <p>注意 {@code matchedType = 0} 表示「未匹配」——库里存的是 NULL，不能写成 {@code matched_type = 0}。
     */
    static String buildWhere(Query query, List<Object> args) {
        StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
        if (query.from() != null) {
            sql.append(" AND event_time >= ?");
            args.add(Timestamp.valueOf(query.from().atStartOfDay()));
        }
        if (query.to() != null) {
            sql.append(" AND event_time < ?");
            args.add(Timestamp.valueOf(query.to().plusDays(1).atStartOfDay()));
        }
        if (query.plateNo() != null && !query.plateNo().isBlank()) {
            sql.append(" AND plate_no LIKE ?");
            args.add("%" + query.plateNo().trim().toUpperCase() + "%");
        }
        // 0 表示「未匹配」（matched_type 为 NULL）：SQL 里 NULL = ? 永远不成立，必须单独写 IS NULL
        if (query.matchedType() != null && query.matchedType() == 0) {
            sql.append(" AND matched_type IS NULL");
        } else if (query.matchedType() != null) {
            sql.append(" AND matched_type = ?");
            args.add(query.matchedType());
        }
        if (query.direction() != null) {
            sql.append(" AND direction = ?");
            args.add(query.direction());
        }
        if (query.gateId() != null) {
            sql.append(" AND gate_id = ?");
            args.add(query.gateId());
        }
        if (query.resultStatus() != null) {
            sql.append(" AND result_status = ?");
            args.add(query.resultStatus());
        }
        if (query.keyword() != null && !query.keyword().isBlank()) {
            sql.append(" AND (plate_no LIKE ? OR matched_name LIKE ? OR person_no LIKE ?)");
            String like = "%" + query.keyword().trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        return sql.toString();
    }
}
