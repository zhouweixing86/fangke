package com.fangke.visitor.vehicle.repository;

import com.fangke.visitor.vehicle.repository.VehicleEventRepository.Query;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 车辆事件落库前的按列截断：一条脏数据不能把整条通行记录顶掉（STRICT 模式会直接报错）。 */
class JdbcVehicleEventRepositoryTest {

    @Test
    @DisplayName("按列宽截断：空值保持 null，超长按上限截断")
    void cutFitsColumn() {
        assertNull(JdbcVehicleEventRepository.cut(null, 16));
        assertEquals("苏A12345", JdbcVehicleEventRepository.cut("苏A12345", 16));
        assertEquals(16, JdbcVehicleEventRepository.cut("苏A123459999999999999", 16).length());
        assertEquals("苏A12345", JdbcVehicleEventRepository.cut("苏A12345", 32));
    }

    private static String where(Query query, List<Object> args) {
        return JdbcVehicleEventRepository.buildWhere(query, args);
    }

    @Test
    @DisplayName("人员类型=0（未匹配）走 IS NULL，不能拼成 matched_type = 0")
    void unmatchedOwnerUsesIsNull() {
        List<Object> args = new ArrayList<>();
        String sql = where(new Query(null, null, null, 0, null, null, null, null), args);

        assertTrue(sql.contains("matched_type IS NULL"), sql);
        assertTrue(args.isEmpty(), args.toString());
    }

    @Test
    @DisplayName("人员类型=员工/访客按下标过滤")
    void ownerTypeFiltersByValue() {
        List<Object> args = new ArrayList<>();
        String sql = where(new Query(null, null, null, 2, null, null, null, null), args);

        assertTrue(sql.contains("matched_type = ?"), sql);
        assertEquals(List.of(2), args);
    }

    @Test
    @DisplayName("方向与结果按值过滤；关键字同时匹配车牌/姓名/人员编号")
    void directionResultAndKeyword() {
        List<Object> args = new ArrayList<>();
        String sql = where(new Query(null, null, null, null, 1, null, 0, " 苏A1 "), args);

        assertTrue(sql.contains("direction = ?"), sql);
        assertTrue(sql.contains("result_status = ?"), sql);
        assertEquals(3, sql.split("LIKE \\?", -1).length - 1, sql);
        assertEquals(List.of(1, 0, "%苏A1%", "%苏A1%", "%苏A1%"), args);
    }

    @Test
    @DisplayName("无任何条件时只有 WHERE 1 = 1，且不带参数")
    void emptyQueryHasNoArgs() {
        List<Object> args = new ArrayList<>();
        String sql = where(new Query(null, null, null, null, null, null, null, null), args);

        assertEquals(" WHERE 1 = 1", sql);
        assertTrue(args.isEmpty());
        assertFalse(sql.contains("IS NULL"));
    }
}
