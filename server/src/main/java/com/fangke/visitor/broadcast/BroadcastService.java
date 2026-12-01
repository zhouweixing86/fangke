package com.fangke.visitor.broadcast;

import com.fangke.visitor.device.model.AccessEvent;
import com.fangke.visitor.vehicle.model.VehicleEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 语音播报编排（docs/03 C-132）：人员/车辆通行成功后，播报「谁进/出厂区」。
 *
 * <p>要点：
 * <ul>
 *   <li>旁路：播报失败只留日志，绝不回滚通行记录、也不阻塞设备回调（单线程队列串行播，避免抢音箱）</li>
 *   <li>防抖：同一个人/同一辆车在冷却窗口内只播一次（设备回调重推、进出门点抖动都会造成重复）</li>
 *   <li>可关：总开关/人员/车辆三个开关都在 sys_config 里，现场随时改</li>
 * </ul>
 */
@Service
public class BroadcastService {

    private static final Logger log = LoggerFactory.getLogger(BroadcastService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_TEXT = 200;
    private static final int DEDUPE_MAX = 500;
    /** 播报队列上限：合成慢时不无限堆积。 */
    private static final int MAX_QUEUE = 20;

    private final BroadcastClient client;
    private final BroadcastSettings settings;
    private final BroadcastLogRepository repository;
    /**
     * 单线程串行播报：音箱只有一个，并发播会互相盖掉；同时不占设备回调线程。
     * 直接用 ThreadPoolExecutor（不用 Executors 包装类），便于读队列积压量。
     */
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(), r -> {
                Thread thread = new Thread(r, "broadcast-worker");
                thread.setDaemon(true);
                return thread;
            });
    private final Map<String, Long> lastAnnounced = new ConcurrentHashMap<>();
    private final Map<String, CachedTts> ttsCache = new ConcurrentHashMap<>();

    public BroadcastService(BroadcastClient client, BroadcastSettings settings,
                            BroadcastLogRepository repository) {
        this.client = client;
        this.settings = settings;
        this.repository = repository;
    }

    /* ---------------- 业务入口 ---------------- */

    /** 人员通行（人脸/刷证/扫码）成功后调用；失败事件、无名事件自动忽略。 */
    public void announcePerson(AccessEvent event) {
        if (event == null || !event.success()) {
            return;
        }
        String name = trimToNull(event.personName());
        if (name == null) {
            return;
        }
        if (!usable()) {
            return;
        }
        if (!settings.personEnabled()) {
            log.debug("人员播报已关，跳过 name={}", name);
            return;
        }
        boolean enter = event.direction() != 0;
        String text = settings.render(enter, name);
        if (text.isBlank()) {
            return;
        }
        String dedupeKey = "P|" + name + "|" + (enter ? "in" : "out");
        if (cooling(dedupeKey)) {
            log.debug("人员播报冷却中，跳过 name={} dir={}", name, event.direction());
            return;
        }
        enqueue(new BroadcastLog(null, BroadcastLog.BIZ_PERSON, enter ? BroadcastLog.DIR_IN : BroadcastLog.DIR_OUT,
                name, event.personNo(), null, text, BroadcastLog.STATUS_PENDING, null,
                client.config().getDeviceIds(), null, null, null, null));
    }

    /** 车辆通行成功后调用（车主/访客姓名 + 车牌）。 */
    public void announceVehicle(VehicleEvent event) {
        if (event == null || event.resultStatus() != VehicleEvent.RESULT_PASS) {
            return;
        }
        String name = trimToNull(event.matchedName());
        if (name == null) {
            log.debug("车辆未匹配到人，不播报 plate={}", event.plateNo());
            return;
        }
        if (!usable()) {
            return;
        }
        if (!settings.vehicleEnabled()) {
            log.debug("车辆播报已关，跳过 name={}", name);
            return;
        }
        boolean enter = event.direction() != 0;
        String text = settings.render(enter, name);
        if (text.isBlank()) {
            return;
        }
        String dedupeKey = "V|" + (event.plateNo() == null ? name : event.plateNo()) + "|" + (enter ? "in" : "out");
        if (cooling(dedupeKey)) {
            log.debug("车辆播报冷却中，跳过 plate={}", event.plateNo());
            return;
        }
        enqueue(new BroadcastLog(null, BroadcastLog.BIZ_VEHICLE, enter ? BroadcastLog.DIR_IN : BroadcastLog.DIR_OUT,
                name, event.personNo(), event.plateNo(), text, BroadcastLog.STATUS_PENDING, null,
                client.config().getDeviceIds(), null, null, null, null));
    }

    /**
     * 管理端「测试播报」：同步播一条自定义文本，返回记录。
     *
     * @throws BroadcastException 未启用或广播系统报错
     */
    public BroadcastLog test(String text, Long operatorId) {
        String content = trimToNull(text);
        if (content == null) {
            throw new BroadcastException("播报内容不能为空");
        }
        if (!settings.env().isEnabled()) {
            throw new BroadcastException("语音播报未启用：请在服务器 .env 里打开 BROADCAST_ENABLED");
        }
        if (!settings.configured()) {
            throw new BroadcastException("语音播报未配置：地址/帐号/口令/终端请配在服务器 .env");
        }
        String announce = cut(content, MAX_TEXT);
        long id = repository.insertPending(new BroadcastLog(null, BroadcastLog.BIZ_PERSON,
                BroadcastLog.DIR_IN, "测试播报", null, null, announce, BroadcastLog.STATUS_PENDING, null,
                settings.env().getDeviceIds(), null, null, null, null));
        log.info("测试播报 operator={} text={}", operatorId, announce);
        run(id, announce);
        return repository.findById(id);
    }

    /** 广播系统连通性 + 终端在线状态（管理端用）。 */
    public Map<String, Object> status() {
        Map<String, Object> view = new LinkedHashMap<>(settings.view());
        List<Map<String, Object>> devices = new ArrayList<>();
        String error = "";
        boolean loginOk = false;
        if (settings.configured()) {
            try {
                client.token();
                loginOk = true;
                devices = client.devices();
            } catch (RuntimeException e) {
                error = e.getMessage();
            }
        } else {
            error = "环境变量未配置（BROADCAST_BASE_URL / USERNAME / PASSWORD / DEVICE_IDS）";
        }
        view.put("loginOk", loginOk);
        view.put("terminals", devices);
        view.put("error", error);
        return view;
    }

    public List<BroadcastLog> logs(LocalDate date, int limit) {
        return repository.list(date, limit);
    }

    public Map<Integer, Integer> stats(LocalDate date) {
        return repository.stats(date);
    }

    /* ---------------- 内部 ---------------- */

    private boolean usable() {
        if (!settings.active()) {
            return false;
        }
        if (client.deviceIds().isEmpty()) {
            log.debug("广播终端未配置有效 device_id，跳过播报");
            return false;
        }
        return true;
    }

    private boolean cooling(String key) {
        long now = System.currentTimeMillis();
        int window = Math.max(0, settings.cooldownSeconds());
        if (window <= 0) {
            return false;
        }
        if (lastAnnounced.size() > DEDUPE_MAX) {
            lastAnnounced.clear();
        }
        Long last = lastAnnounced.get(key);
        if (last != null && now - last < window * 1000L) {
            return true;
        }
        lastAnnounced.put(key, now);
        return false;
    }

    private void enqueue(BroadcastLog entry) {
        long id;
        try {
            id = repository.insertPending(entry);
        } catch (RuntimeException e) {
            log.warn("播报记录入库失败：{}", e.getMessage());
            return;
        }
        // 队列兜底：合成偶尔会慢（讯飞侧排队），积压太多就跳过，别让闸机事件的播报越拖越久
        if (worker.getQueue().size() >= MAX_QUEUE) {
            repository.finish(id, BroadcastLog.STATUS_SKIP, null, null, "播报队列已满，跳过", null);
            log.warn("播报队列已满（{}），跳过 text={}", worker.getQueue().size(), entry.announceText());
            return;
        }
        try {
            worker.execute(() -> run(id, entry.announceText()));
        } catch (RuntimeException e) {
            log.warn("播报任务排队失败：{}", e.getMessage());
            repository.finish(id, BroadcastLog.STATUS_FAIL, null, null, "任务排队失败", null);
        }
    }

    /** 真正走一遍：建文本 → 等合成 → 推任务 → 清理。 */
    private void run(long logId, String text) {
        long started = System.currentTimeMillis();
        Long ttsId = null;
        boolean cached = false;
        try {
            CachedTts hit = cachedTts(text);
            if (hit != null) {
                ttsId = hit.ttsId();
                cached = true;
            } else {
                ttsId = synthesize(text);
                rememberTts(text, ttsId);
            }
            client.play(List.of(ttsId));
            int cost = (int) (System.currentTimeMillis() - started);
            repository.finish(logId, BroadcastLog.STATUS_OK, ttsId, client.config().getDeviceIds(), null, cost);
            log.info("语音播报成功 text={} ttsId={} 缓存={} cost={}ms", text, ttsId, cached, cost);
        } catch (RuntimeException e) {
            // 缓存里那条音频可能已被删/被清空，丢掉缓存，下次重新合成
            if (cached && ttsId != null) {
                ttsCache.remove(text);
                if (client.config().isCleanup()) {
                    client.deleteTts(ttsId);
                }
            }
            int cost = (int) (System.currentTimeMillis() - started);
            repository.finish(logId, BroadcastLog.STATUS_FAIL, ttsId, null, e.getMessage(), cost);
            log.warn("语音播报失败 text={} 原因={}", text, e.getMessage());
        } finally {
            // 没开缓存时按老规矩播完就删，避免预设文本越攒越多
            if (ttsId != null && !cached && ttsCacheTtlMs() <= 0 && client.config().isCleanup()) {
                client.deleteTts(ttsId);
            }
        }
    }

    /** 建文本 + 等合成；讯飞侧偶尔排队慢，失败重试一次再判失败。 */
    private long synthesize(String text) {
        BroadcastException last = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            String ttsName = "播报 " + LocalDateTime.now().format(TIME) + " " + cut(text, 20);
            long id = client.createTts(ttsName, text);
            if (client.waitReady(id, ttsName, client.config().getReadyTimeoutMs())) {
                return id;
            }
            if (client.config().isCleanup()) {
                client.deleteTts(id);
            }
            log.warn("语音合成第 {} 次未完成，重试 text={}", attempt, text);
            last = new BroadcastException("语音合成超时（讯飞合成未完成）");
        }
        throw last == null ? new BroadcastException("语音合成失败") : last;
    }

    /* ---------------- 音频缓存（同一句话不重复合成） ---------------- */

    private record CachedTts(long ttsId, long createdAt) {
    }

    private long ttsCacheTtlMs() {
        return client.config().getCacheTtlSeconds() * 1000L;
    }

    private CachedTts cachedTts(String text) {
        long ttl = ttsCacheTtlMs();
        if (ttl <= 0) {
            return null;
        }
        CachedTts cached = ttsCache.get(text);
        if (cached == null) {
            return null;
        }
        if (System.currentTimeMillis() - cached.createdAt() > ttl) {
            ttsCache.remove(text);
            return null;
        }
        return cached;
    }

    private void rememberTts(String text, long ttsId) {
        if (ttsCacheTtlMs() <= 0) {
            return;
        }
        ttsCache.put(text, new CachedTts(ttsId, System.currentTimeMillis()));
        int max = Math.max(10, client.config().getCacheMaxEntries());
        while (ttsCache.size() > max) {
            String oldestKey = null;
            CachedTts oldest = null;
            for (Map.Entry<String, CachedTts> entry : ttsCache.entrySet()) {
                if (oldest == null || entry.getValue().createdAt() < oldest.createdAt()) {
                    oldest = entry.getValue();
                    oldestKey = entry.getKey();
                }
            }
            if (oldestKey == null) {
                break;
            }
            ttsCache.remove(oldestKey);
            if (client.config().isCleanup()) {
                client.deleteTts(oldest.ttsId());
            }
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String cut(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 队列积压（管理端展示用）。 */
    public int queued() {
        return worker.getQueue().size();
    }

    /** 仅用于单测：把内部防抖计数归零。 */
    void resetDedupeForTest() {
        lastAnnounced.clear();
    }
}
