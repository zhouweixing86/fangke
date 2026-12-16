package com.fangke.visitor.appointment.repository;

import com.fangke.visitor.appointment.model.Visitor;

import java.util.Optional;

public interface VisitorRepository {

    Optional<Visitor> findById(Long id);

    Optional<Visitor> findByIdCardHmac(String idCardHmac);

    Optional<Visitor> findByPhoneHmac(String phoneHmac);

    long insert(Visitor visitor);

    void update(Visitor visitor);

    /** 访客照片（V14）：只写人脸两列，避免覆盖其他字段。 */
    void updateFace(Long visitorId, String ossKey, int status);

    void recordConsent(Long visitorId, int consentType, String version, String ip, String ua);

    /** 当日最大访客编号（用于生成 V+yyyyMMdd+4位序号）。 */
    Optional<String> findMaxPersonNoByPrefix(String prefix);

    /** 微信小程序 openid 反查访客（一键登录）。 */
    Optional<Visitor> findByWxOpenid(String wxOpenid);

    /**
     * 按人员编号找访客。删除设备名单时用：授权已经撤销，不能再通过 access_grant 反查证件号。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法。
     */
    default Optional<Visitor> findByPersonNo(String personNo) {
        return Optional.empty();
    }

    /** 绑定 openid（首次预约成功后写入，后续一键登录直接命中）。 */
    void bindWxOpenid(Long visitorId, String wxOpenid);

    /**
     * 「档案主微信」绑定（2026-12-16）：只在这个访客还没有主微信、且该微信也没绑给别的访客时才写入。
     *
     * <p>旧口径是每次提交预约都把 visitor.wx_openid 改成提交者的 openid（抢占），
     * 导致原微信看不到自己的单、别人提交这张身份证反而继承了全部历史。默认实现沿用旧行为，
     * 方便测试替身；生产实现见 {@code JdbcVisitorRepository}。
     */
    default void bindWxOpenidIfAbsent(Long visitorId, String wxOpenid) {
        bindWxOpenid(visitorId, wxOpenid);
    }

    /**
     * 访客绑定的 openid（订阅消息投递用）。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法。
     */
    default Optional<String> findWxOpenidById(Long visitorId) {
        return Optional.empty();
    }

    /**
     * 批量取访客姓名（id → name）。车闸车牌对账每 20 秒一次，逐单 findById 会变成 N+1。
     *
     * <p>默认实现兜底，JDBC 实现走单条 IN 查询。
     */
    default java.util.Map<Long, String> findNamesByIds(java.util.Collection<Long> ids) {
        java.util.Map<Long, String> view = new java.util.LinkedHashMap<>();
        if (ids == null) {
            return view;
        }
        for (Long id : ids) {
            findById(id).ifPresent(v -> view.put(id, v.getName()));
        }
        return view;
    }

    /**
     * 批量取「已拉黑」的访客 id。
     *
     * <p>车闸车牌清单要排除他们：访客被拉黑后，即使预约单还在有效期内，也不能继续放行。
     */
    default java.util.Set<Long> findBlacklistedIds(java.util.Collection<Long> ids) {
        java.util.Set<Long> view = new java.util.LinkedHashSet<>();
        if (ids == null) {
            return view;
        }
        for (Long id : ids) {
            findById(id).filter(v -> v.isBlacklist()).ifPresent(v -> view.add(id));
        }
        return view;
    }
}

