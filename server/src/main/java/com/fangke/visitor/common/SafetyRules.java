package com.fangke.visitor.common;

import java.util.List;

/**
 * 二三五处「安全作业十个必须」（甲方要求在小程序与后台同时展示）。
 *
 * <p>放在后端做**单一数据源**：小程序、管理端都读
 * {@code GET /api/public/safety-rules}，以后改文案只改这里一处，
 * 不用两端各抄一遍、也不会出现说法不一致。
 */
public final class SafetyRules {

    private SafetyRules() {
    }

    /** 标题（带引号，前端原样展示）。 */
    public static final String TITLE = "二三五处安全作业“十个必须”";

    /** 页面底部提示语（整改第 18 项：后台可改，改完小程序刷新即生效）。 */
    public static final String FOOTER = "进入厂区作业前请逐条确认，违反者按本单位安全管理规定处理。";

    /** 版本与生效日期：文案调整时同步改，前端会展示「更新日期」。 */
    public static final String VERSION = "v1.0";
    public static final String UPDATED_AT = "2026-11-29";

    /** 一条规则。 */
    public record Rule(int no, String title) {
    }

    /** 十条规则（顺序即展示顺序）。 */
    public static final List<Rule> RULES = List.of(
            new Rule(1, "特种作业、特种设备作业人员必须持证上岗。"),
            new Rule(2, "作业设备必须定期检验和维护保养，设备处于性能良好状态下才能作业。"),
            new Rule(3, "遇有高温、大风、雨雪等恶劣天气时必须进行安全评估，不具备安全作业条件不得作业。"),
            new Rule(4, "作业人员必须经安全教育和安全交底，不得违规作业。"),
            new Rule(5, "有限空间作业、动火作业等危险作业必须履行审批手续，未经审批不得擅自作业。"),
            new Rule(6, "作业人员必须按规定穿戴、使用劳动防护用品。"),
            new Rule(7, "作业区必须设立警戒标识或禁行标线，严格进出审查，非作业人员、车辆不得进入作业区域。"),
            new Rule(8, "国储、代储作业必须划分区域，避免交叉作业。"),
            new Rule(9, "作业现场必须落实安全监护，没有安全管理人员监护不准作业。"),
            new Rule(10, "发现重大现实风险、安全隐患必须立即停止作业，不得冒险作业。"));
}
