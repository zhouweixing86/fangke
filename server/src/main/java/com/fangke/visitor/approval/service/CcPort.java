package com.fangke.visitor.approval.service;

/**
 * 审批抄送出口（V24）。
 *
 * <p>抄送**只通知、不阻断流程**，所以单独抽一个端口：审批服务只管"什么时候该抄送"，
 * 具体发给谁（角色下的哪些账号）、走什么渠道（当前只站内）由实现决定。
 */
public interface CcPort {

    /**
     * 按角色抄送：给该角色下所有启用账号各发一条站内消息。
     *
     * @param stage 触发点描述，如「提交时」「节点『保安审核』通过后」，用于消息文案与去重
     */
    void ccToRole(String roleCode, Long appointmentId, String appointmentNo, String visitorName,
                  String timeRange, String stage);

    /**
     * 按部门抄送（整改）：给该部门二维码绑定的人各发一条站内消息。
     *
     * <p>用 {@code DEPT:<deptId>} 形式写在 {@code approval_cc.target_value} 里，
     * 这样不用改表结构就能表达「抄送安全保卫科」这类按部门的抄送。
     */
    default void ccToDept(String deptId, Long appointmentId, String appointmentNo, String visitorName,
                          String timeRange, String stage) {
    }

    static CcPort noop() {
        return new CcPort() {
            @Override
            public void ccToRole(String roleCode, Long appointmentId, String appointmentNo,
                                 String visitorName, String timeRange, String stage) {
            }
        };
    }
}
