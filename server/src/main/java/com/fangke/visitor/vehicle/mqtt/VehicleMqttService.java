package com.fangke.visitor.vehicle.mqtt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.config.AppProperties;
import com.fangke.visitor.device.model.Device;
import com.fangke.visitor.device.model.PlatePayload;
import com.fangke.visitor.vehicle.service.VehicleAccessService;
import com.fangke.visitor.vehicle.service.VehicleDeviceService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 车闸车牌 MQTT 下发与识别结果接收（docs/22）。
 *
 * <p>平台 → 相机：往 {@code download/{SN}} 发白名单增/删报文；
 * 相机 → 平台：订阅 {@code upload/+}，把识别结果落到车辆通行记录（复用现有判定逻辑）。
 *
 * <p>报文按相机「标准协议」的信封：{@code {command, data, requestId, sn, time, version}}，
 * 其中 {@code data} 是一段**被转义的 JSON 字符串**（实测相机上行就是这样，见 docs/23）。
 * 模板可在配置里改（{@code fangke.vehicle.mqtt.*-template}），换固件/换字段名时不用改代码。
 */
@Service
public class VehicleMqttService {

    private static final Logger log = LoggerFactory.getLogger(VehicleMqttService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 相机 `imgT` 的紧凑时间格式。 */
    private static final DateTimeFormatter COMPACT_DATETIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** V1 固定车的到期日只有日期。 */
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    /** 宽松车牌识别：汉字 + 字母 + 5~6 位字母数字。 */
    private static final Pattern PLATE_PATTERN =
            Pattern.compile("[京津冀晋蒙辽吉黑沪苏浙皖闽赣鲁豫鄂湘粤桂琼渝川贵云藏陕甘青宁新][A-Z][A-Z0-9]{4,6}");
    /** 相机 `Conn` 上行里的内网 IP：`devIP~192.168.1.4`。 */
    private static final Pattern DEVICE_IP =
            Pattern.compile("devIP~([0-9]{1,3}(?:\\.[0-9]{1,3}){3})");
    /** 心跳刷新在线状态的限流（SN → 最近一次刷新时间戳）。 */
    private final Map<String, Long> lastTouch = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 下行 {@code requestId} 单调递增。
     *
     * <p>一次全量对齐要在几十毫秒里发十几条报文，纯 {@code System.currentTimeMillis()} 会重号，
     * 回执就分不清是哪条车牌被拒了（协议回执不带车牌）。
     */
    private static final java.util.concurrent.atomic.AtomicLong REQUEST_SEQ =
            new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis() * 1000L);

    /** 已发出、还没回执的白名单下行：{@code 设备SN|requestId} → 这批影响的车辆牌。 */
    private final Map<String, PendingOp> pendingOps = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long PENDING_TTL_MS = 10 * 60_000L;

    private record PendingOp(String deviceSn, List<String> plates, boolean add, long at) {
    }

    /** 相机标准协议版本号（实测上行固定 1.0.1）。 */
    private static final String PROTOCOL_VERSION = "1.0.1";
    private static final String PROTOCOL_SUFFIX =
            "\"requestId\":\"${requestId}\",\"sn\":\"${sn}\",\"time\":\"${time}\",\"version\":\"" + PROTOCOL_VERSION + "\"}";

    /**
     * 增加固定车（增量，有则更新有效期、无则新增），见协议 §4.4.8。
     *
     * <p>白名单在 MQTT 标准协议里叫「固定车 CarInfo」，不是本地接口的 AddNameList。
     * V1 只有到期日（{@code time}），没有生效起始时间；V2 的 AddCarInfoV2 在
     * 实测固件（APP 21.1.22.15541_20260408）上回 {@code Unknow CMD}，所以默认用 V1。
     */
    private static final String DEFAULT_ADD = "{\"command\":\"AddCarInfo\",\"data\":\"{\\\"carInfoList\\\":["
            + "{\\\"plate\\\":\\\"${plate}\\\",\\\"type\\\":${type},\\\"time\\\":\\\"${endDate}\\\"}]}\","
            + PROTOCOL_SUFFIX;
    /** 删除固定车，见协议 §4.4.9（V1/V2 共用，实测可用）。 */
    private static final String DEFAULT_DELETE = "{\"command\":\"DeleteCarInfo\",\"data\":\"{\\\"plateList\\\":[\\\"${plate}\\\"]}\","
            + PROTOCOL_SUFFIX;
    /** 全量对齐：一次下发多条 AddCarInfo（比 DlCarInfo 需要托管 CSV 文件更简单）。 */
    private static final String DEFAULT_IMPORT = "{\"command\":\"AddCarInfo\",\"data\":\"{\\\"carInfoList\\\":[${items}]}\","
            + PROTOCOL_SUFFIX;
    /** 使能下行回执，见协议 §4.4.21：设备 Conn 上行后由平台下发，之后每条下行都会回 errCode。 */
    private static final String ENABLE_REPLY = "{\"command\":\"EnableReply\",\"data\":\"{\\\"enable\\\":1}\","
            + PROTOCOL_SUFFIX;
    /** 开闸，见协议 §4.4.2（data 为空串）。 */
    private static final String OPEN_GATE = "{\"command\":\"Open\",\"data\":\"\"," + PROTOCOL_SUFFIX;
    /**
     * 清空相机里存储的数据，见协议 §4.4.23。
     *
     * <p>{@code clearCarInfo=1} 会清掉「固定车信息（名单）+ 放行规则」，清完必须重新下发名单和放行规则；
     * 这是「强制同步」纠正「有人在相机本地导入名单」的唯一可靠手段（协议没有读名单指令）。
     */
    private static final String CLEAR_DATA =
            "{\"command\":\"ClearData\",\"data\":\"{\\\"clearCarInfo\\\":1}\"," + PROTOCOL_SUFFIX;
    /**
     * 图片上传方式，见协议 §4.4.1：{@code type=0} 表示图片以 BASE64 走 MQTT 回传（不需要任何云 OSS），
     * {@code type=1} 表示由相机自己传阿里云 OSS。
     *
     * <p>现场相机出厂配的是厂商的 OSS 桶（早就失效，实测上报的图片链接 404），所以默认改成 0：
     * 图片随识别结果回传，平台自己存到 MinIO，链接由我们的服务提供，不依赖第三方账号。
     */
    private static final String IMAGE_BASE64 = "{\"command\":\"Image\",\"data\":\"{\\\"type\\\":0}\","
            + PROTOCOL_SUFFIX;
    /**
     * 协议配置开关，见协议 §4.4.22：设备 Conn 后下发。
     *
     * <p>`enableReply=1` 让相机每条下行都回执；`enableOffline=1` 让它在断网期间缓存识别结果、
     * 恢复后补传（否则现场网络抖一下，那几辆车的通行记录就丢了）。
     */
    private static final String CONFIG_SWITCH =
            "{\"command\":\"Config\",\"data\":\"{\\\"enableReply\\\":1,\\\"enableOffline\\\":1}\"," + PROTOCOL_SUFFIX;


    /** 心跳新鲜度阈值（秒）：超过这个时间没有心跳就认为相机离线（心跳间隔 5 秒，留足抖动余量）。 */
    private static final int OFFLINE_SECONDS = 120;

    private final AppProperties props;
    private final VehicleMqttGateway gateway;
    private final VehicleMqttLogRepository logRepository;
    private final VehicleAccessService accessService;
    private final VehicleDeviceService deviceService;
    private final com.fangke.visitor.vehicle.service.VehiclePlateService plateService;
    private final VehicleMqttPlateStateRepository stateRepository;

    /**
     * 专用于「回调线程里触发的下行」。
     *
     * <p>Paho 的 {@code messageArrived} 是接收线程回调，在里面直接 {@code publish} 会
     * 把接收线程堵住（PINGRESP 处理不了 → 30s 后判定 keepalive 超时 → 连接被杀、下发卡死），
     * 所以相机 {@code Conn} 上行后的 {@code EnableReply} 必须扔到别的线程发。
     */
    private final ExecutorService sideChannel = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "vehicle-mqtt-side");
        thread.setDaemon(true);
        return thread;
    });

    public VehicleMqttService(AppProperties props, VehicleMqttGateway gateway,
                              VehicleMqttLogRepository logRepository,
                              VehicleAccessService accessService,
                              VehicleDeviceService deviceService,
                              com.fangke.visitor.vehicle.service.VehiclePlateService plateService,
                              VehicleMqttPlateStateRepository stateRepository) {
        this.props = props;
        this.gateway = gateway;
        this.logRepository = logRepository;
        this.accessService = accessService;
        this.deviceService = deviceService;
        this.plateService = plateService;
        this.stateRepository = stateRepository;
    }

    @PostConstruct
    public void registerListener() {
        gateway.setListener(this::onUpload);
    }

    @PreDestroy
    void shutdownSideChannel() {
        sideChannel.shutdownNow();
    }

    /* ---------------- 平台 → 相机 ---------------- */

    /** 新增/更新一条车牌（有效期到日）。 */
    public Map<String, Object> addPlate(String deviceSn, String plateNo, LocalDateTime begin, LocalDateTime end) {
        String plate = VehicleAccessService.normalize(plateNo);
        if (plate.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "车牌号不能为空");
        }
        LocalDateTime endAt = end == null ? LocalDateTime.now().plusDays(1) : end;
        LocalDateTime beginAt = begin == null ? LocalDateTime.now() : begin;
        String payload = sendAdd(deviceSn, plate, beginAt, endAt);
        // 手工下发也记对账状态：否则下一次定时对账会因为它「不在状态表里」而被清掉，
        // 或者反过来——手工删掉的车牌会被判定成「已下发」而永远不再补。
        stateRepository.upsert(deviceSn, plate, manualFingerprint(beginAt, endAt));
        return result("ADD", deviceSn, plate, payload);
    }

    /** 删除一条车牌。 */
    public Map<String, Object> deletePlate(String deviceSn, String plateNo) {
        String plate = VehicleAccessService.normalize(plateNo);
        if (plate.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "车牌号不能为空");
        }
        String payload = sendDelete(deviceSn, plate);
        // 手工删除同时清对账状态：如果这个车牌仍在期望清单里（员工/访客还有效），
        // 下一轮定时对账会自动补回来，避免「相机里没了但平台以为还在」。
        stateRepository.remove(deviceSn, plate);
        return result("DELETE", deviceSn, plate, payload);
    }

    /** 只负责发 `AddCarInfo` + 留痕，状态由调用方维护（定时对账与手工下发口径不同）。 */
    private String sendAdd(String deviceSn, String plate, LocalDateTime begin, LocalDateTime end) {
        plate = VehicleAccessService.normalize(plate);
        String template = template(props.getVehicle().getMqtt().getAddTemplate(), DEFAULT_ADD);
        Map<String, String> values = envelopeValues(deviceSn, Map.of(
                "plate", plate,
                "type", String.valueOf(props.getVehicle().getMqtt().getPlateType()),
                "begin", DATETIME.format(begin),
                "end", DATETIME.format(end),
                "endDate", DATE.format(end)));
        String payload = fill(template, values);
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "下发/更新车牌 " + plate);
        rememberPendingOp(deviceSn, List.of(plate), true, values.get("requestId"));
        return payload;
    }

    /** 记下「哪条 requestId 影响了哪些车牌」，失败回执靠它只回滚这一批，不清整表。 */
    private void rememberPendingOp(String deviceSn, List<String> plates, boolean add, String requestId) {
        if (requestId == null || requestId.isBlank() || plates.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (pendingOps.size() > 5000) {
            pendingOps.values().removeIf(v -> now - v.at() > PENDING_TTL_MS);
        }
        pendingOps.put(pendingKey(deviceSn, requestId), new PendingOp(deviceSn, List.copyOf(plates), add, now));
    }

    private static String pendingKey(String deviceSn, String requestId) {
        return deviceSn + "|" + requestId;
    }

    /** 相机处理白名单是串行的：逐条下发之间留一点间隔，避免「White name list process busy」。 */
    private void pauseBetweenSends() {
        int interval = props.getVehicle().getMqtt().getSendIntervalMs();
        if (interval <= 0) {
            return;
        }
        try {
            Thread.sleep(interval);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 失败回执：只回滚这条回执影响的那些车牌。
     *
     * <p>新增被拒 → 删掉对账状态，下一轮重推；删除被拒 → 写一个「待删」指纹，
     * 下一轮对账发现它不在期望清单里会再发一次 {@code DeleteCarInfo}。
     */
    private void rollback(PendingOp pending, String reason) {
        try {
            for (String plate : pending.plates()) {
                if (pending.add()) {
                    stateRepository.remove(pending.deviceSn(), plate);
                } else {
                    stateRepository.upsert(pending.deviceSn(), plate, "PENDING_DELETE");
                }
            }
            log.warn("设备 {} 的车牌 {} 被拒（{}），只回滚这一批，下一轮自动重推",
                    pending.deviceSn(), String.join(",", pending.plates()), reason);
        } catch (Exception e) {
            log.warn("回滚车牌对账状态失败 device={}：{}", pending.deviceSn(), e.getMessage());
        }
    }


    /** 只负责发 `DeleteCarInfo` + 留痕。 */
    private String sendDelete(String deviceSn, String plate) {
        plate = VehicleAccessService.normalize(plate);
        String template = template(props.getVehicle().getMqtt().getDeleteTemplate(), DEFAULT_DELETE);
        Map<String, String> values = envelopeValues(deviceSn, Map.of("plate", plate));
        String payload = fill(template, values);
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "删除车牌 " + plate);
        rememberPendingOp(deviceSn, List.of(plate), false, values.get("requestId"));
        return payload;
    }

    /** 全量覆盖车牌（员工 + 当天已授权访客），用于对齐。 */
    public Map<String, Object> importPlates(String deviceSn, List<PlatePayload> plates) {
        int type = props.getVehicle().getMqtt().getPlateType();
        List<String> items = new ArrayList<>();
        for (PlatePayload plate : plates) {
            items.add(carInfo(plate.plateNo(), type,
                    plate.validTo() == null ? LocalDateTime.now().plusYears(10) : plate.validTo()));
        }
        String template = template(props.getVehicle().getMqtt().getImportTemplate(), DEFAULT_IMPORT);
        Map<String, String> values = envelopeValues(deviceSn, Map.of("items", String.join(",", items)));
        String payload = fill(template, values);
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "全量下发 " + plates.size() + " 条车牌");
        rememberPendingOp(deviceSn,
                plates.stream().map(PlatePayload::plateNo).toList(), true, values.get("requestId"));
        // 同步更新对账状态：手动「全量对齐」之后，定时任务不应再把这批车牌重复推一遍；
        // 清单里没有的车牌把状态清掉，下一轮定时任务会补一条 DeleteCarInfo。
        Set<String> desired = new LinkedHashSet<>();
        for (PlatePayload plate : plates) {
            desired.add(plate.plateNo());
            stateRepository.upsert(deviceSn, plate.plateNo(), fingerprint(plate));
        }
        for (String existing : stateRepository.fingerprints(deviceSn).keySet()) {
            if (!desired.contains(existing)) {
                stateRepository.remove(deviceSn, existing);
            }
        }
        Map<String, Object> view = result("IMPORT", deviceSn, "", payload);
        view.put("count", plates.size());
        return view;
    }

    /** 使能下行回执（协议 §4.4.21）：设备 Conn 上行后下发，之后每条下行都回 errCode。 */
    public Map<String, Object> enableReply(String deviceSn) {
        String payload = fill(ENABLE_REPLY, envelopeValues(deviceSn, Map.of()));
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "使能下行回执");
        return result("ENABLE_REPLY", deviceSn, "", payload);
    }

    /** 下发协议配置开关（回执 + 离线结果补传），见协议 §4.4.22。 */
    public Map<String, Object> applyConfig(String deviceSn) {
        String payload = fill(CONFIG_SWITCH, envelopeValues(deviceSn, Map.of()));
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "配置：回执 + 离线结果补传");
        return result("CONFIG", deviceSn, "", payload);
    }

    /**
     * 下发「放行规则」，见协议 §4.4.6（DlPassRule）。
     *
     * <p>相机出厂的白名单机制是 <b>脱机后自动开闸</b>：在线时它只把识别结果报给平台、自己不开闸，
     * 要等平台下 {@code Open}。我们这套是「平台维护名单、相机本地放行」，所以把白名单改成
     * {@code wcarTiming=3}（全启用）——名单车到闸口由相机直接开闸，不依赖平台实时回指令，
     * 网络抖一下也不影响进场；临时车/黑名单保持不自动放行。
     */
    public Map<String, Object> applyPassRule(String deviceSn) {
        AppProperties.Vehicle.Mqtt cfg = props.getVehicle().getMqtt();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("tcarTiming", cfg.getTcarTiming());
        data.put("wcarTiming", cfg.getWcarTiming());
        data.put("bcarTiming", cfg.getBcarTiming());
        data.put("tcarAct", act("1,欢迎光临,车类,车牌,通行时间", "26:欢迎光临", 0));
        data.put("wcarAct", act("1,欢迎光临,车类,车牌,通行时间", "26:欢迎光临", 1));
        data.put("bcarAct", act("1,禁止通行,车类,车牌", "26:禁止通行", 0));
        String payload;
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("command", "DlPassRule");
            envelope.put("data", MAPPER.writeValueAsString(data));
            envelope.putAll(envelopeValues(deviceSn, Map.of()));
            envelope.put("version", PROTOCOL_VERSION);
            payload = MAPPER.writeValueAsString(envelope);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "放行规则报文生成失败：" + e.getMessage());
        }
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "放行规则：白名单自动开闸");
        return result("PASS_RULE", deviceSn, "", payload);
    }

    /** 一条屏显/语音/开闸动作（协议 §4.4.6 的 show 结构）。 */
    private static String act(String items, String voice, int action) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("cmdName", "SetLCDItems");
        map.put("template", 1);
        map.put("adID", 0);
        map.put("items", items);
        map.put("voice", voice);
        map.put("action", action);
        try {
            return MAPPER.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 人工远程开闸（协议 §4.4.2）。
     *
     * <p>传了车牌就按车牌判定一次，把匹配到的人写进通行记录（能和该员工的通行记录合并）；
     * 不传车牌只记一条「人工开闸」，不进按人汇总。
     */
    public Map<String, Object> openGate(String deviceSn, String plateNo, String operator) {
        // 先按心跳判断在线：相机是 MQTT 客户端（cleanSession=1），离线期间发的指令它会丢，
        // 直接回「开闸成功」会让人以为闸开了。离线就明确报错。
        Device device = requireOnlineDevice(deviceSn, "开闸指令收不到，请先确认现场网络");
        Long gateId = device.getGateId();
        int direction = device.getDirection();
        String plate = plateNo == null ? "" : VehicleAccessService.normalize(plateNo);

        String payload = fill(OPEN_GATE, envelopeValues(deviceSn, Map.of()));
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload,
                "人工开闸" + (plate.isEmpty() ? "" : " " + plate) + (operator == null ? "" : "（" + operator + "）"));

        try {
            VehicleAccessService.Decision judged = plate.isEmpty() ? null : accessService.judge(plate, gateId, LocalDateTime.now());
            VehicleAccessService.Decision decision = new VehicleAccessService.Decision(true,
                    "人工远程开闸" + (operator == null ? "" : "（" + operator + "）"),
                    judged == null ? null : judged.matchedType(),
                    judged == null ? null : judged.matchedId(),
                    judged == null ? null : judged.matchedName(),
                    judged == null ? null : judged.personNo());
            accessService.record("MQA" + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                    deviceSn, gateId, plate, direction, LocalDateTime.now(), null, decision, null, null, payload);
        } catch (Exception e) {
            log.warn("人工开闸记录写入失败 device={}：{}", deviceSn, e.getMessage());
        }
        Map<String, Object> view = result("OPEN", deviceSn, plate, payload);
        view.put("operator", operator == null ? "" : operator);
        return view;
    }

    /**
     * 强制同步：先让相机清空本地名单与放行规则（{@code ClearData}），再按平台数据全量重推。
     *
     * <p>用在「怀疑相机里的名单和平台对不上」的时候——协议没有读名单指令，没法逐条比对；
     * 唯一可靠的做法就是清空后重建。现场有人在相机上手工导入/删除名单时，点这个按钮即可回到平台的账。
     */
    public Map<String, Object> forceResync(String deviceSn) {
        Device device = requireOnlineDevice(deviceSn, "清空/重推指令收不到，请先确认现场网络");
        String payload = fill(CLEAR_DATA, envelopeValues(deviceSn, Map.of()));
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "强制同步：清空相机本地名单与放行规则");
        // 相机处理 ClearData 是异步的，等一会儿再推，避免和随后的 AddCarInfo 抢
        try {
            Thread.sleep(2500L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        stateRepository.removeDevice(deviceSn);
        Map<String, Object> repushed = syncDevicePlates(deviceSn, device.getGateId());
        // ClearData 连放行规则一起清了，这里补回去（否则相机不认识名单车，闸不会自己开）
        applyPassRule(deviceSn);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("deviceSn", deviceSn);
        view.put("cleared", true);
        view.put("repushed", repushed);
        view.put("connected", gateway.isConnected());
        return view;
    }

    /**
     * 强制同步全部车闸：逐台在线相机执行「清空 → 全量重推 → 补发放行规则」。
     *
     * <p>离线的相机直接跳过并说明原因——指令发出去它也收不到，不如让人到现场处理；
     * 一台失败不影响其它台，返回里逐台给结果。
     */
    public Map<String, Object> forceResyncAll() {
        List<Map<String, Object>> results = new ArrayList<>();
        int succeeded = 0;
        for (Device device : deviceService.list(null)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("deviceSn", device.getDeviceSn());
            row.put("deviceName", device.getDeviceName());
            try {
                row.put("result", forceResync(device.getDeviceSn()));
                row.put("status", "CLEARED");
                succeeded++;
            } catch (Exception e) {
                row.put("status", "SKIPPED");
                row.put("error", e.getMessage());
            }
            results.add(row);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("deviceTotal", results.size());
        view.put("succeeded", succeeded);
        view.put("devices", results);
        return view;
    }

    /** 最近一次下行被相机拒绝的回执（errCode≠0）；没有则返回 null。 */
    public Map<String, Object> lastFailure(String deviceSn) {
        return logRepository.lastFailure(deviceSn);
    }

    /** 最近一次下行回执（成功/失败都算），用于判断对账状态是否已被相机确认。 */
    public Map<String, Object> lastReply(String deviceSn) {
        return logRepository.lastReply(deviceSn);
    }

    /** 找设备并确认在线（心跳新鲜）；离线时给可读原因——相机是 MQTT 客户端，离线发的指令会丢。 */
    private Device requireOnlineDevice(String deviceSn, String offlineHint) {
        Device device = deviceService.list(null).stream()
                .filter(d -> deviceSn.equals(d.getDeviceSn()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "设备不存在：" + deviceSn + "（先在「设备管理 → 车闸相机」登记）"));
        if (!device.isFreshOnline(OFFLINE_SECONDS)) {
            String last = device.getLastHeartbeat() == null ? "从未上报"
                    : DATETIME.format(device.getLastHeartbeat());
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "车闸相机当前离线（最近心跳 " + last + "），" + offlineHint);
        }
        return device;
    }

    /**
     * 把平台期望车牌同步到某台相机（差分）：新增/变更发 {@code AddCarInfo}，不在清单里的发 {@code DeleteCarInfo}。
     *
     * <p>这是「员工车牌 / 访客车牌自动下发、停用与到期自动删除」的落地点，由定时对账与相机上线触发。
     */
    public synchronized Map<String, Object> syncDevicePlates(String deviceSn, Long gateId) {
        List<PlatePayload> desired = plateService.snapshot(gateId);
        Map<String, String> existing = stateRepository.fingerprints(deviceSn);
        int added = 0;
        int updated = 0;
        int removed = 0;
        int unchanged = 0;
        Set<String> desiredPlates = new LinkedHashSet<>();
        boolean firstSend = true;
        for (PlatePayload plate : desired) {
            desiredPlates.add(plate.plateNo());
            String fingerprint = fingerprint(plate);
            String last = existing.get(plate.plateNo());
            if (fingerprint.equals(last)) {
                unchanged++;
                continue;
            }
            // 没写有效期的（员工长期车）给 10 年，别按「明天到期」下发
            LocalDateTime end = plate.validTo() == null
                    ? LocalDateTime.now().plusYears(10) : plate.validTo();
            if (!firstSend) {
                pauseBetweenSends();
            }
            firstSend = false;
            sendAdd(deviceSn, plate.plateNo(),
                    plate.validFrom() == null ? LocalDateTime.now() : plate.validFrom(), end);
            stateRepository.upsert(deviceSn, plate.plateNo(), fingerprint);
            if (last == null) {
                added++;
            } else {
                updated++;
            }
        }
        for (String plate : existing.keySet()) {
            if (!desiredPlates.contains(plate)) {
                if (!firstSend) {
                    pauseBetweenSends();
                }
                firstSend = false;
                sendDelete(deviceSn, plate);
                stateRepository.remove(deviceSn, plate);
                removed++;
            }
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("deviceSn", deviceSn);
        view.put("desired", desired.size());
        view.put("added", added);
        view.put("updated", updated);
        view.put("removed", removed);
        view.put("unchanged", unchanged);
        return view;
    }

    /** 相机是否可下发（开关打开且 broker 已连）。 */
    public boolean ready() {
        return props.getVehicle().getMqtt().isEnabled() && gateway.isConnected();
    }

    /** 车牌内容指纹：类型 + 起止时间，变了就重新下发（相机侧覆盖更新）。 */
    private String fingerprint(PlatePayload plate) {
        return props.getVehicle().getMqtt().getPlateType() + "|"
                + (plate.validFrom() == null ? "" : DATETIME.format(plate.validFrom())) + "|"
                + (plate.validTo() == null ? "" : DATETIME.format(plate.validTo()));
    }

    /** 手工下发用的指纹（按实际下发的时间段记，下一次对账会按业务数据重新算）。 */
    private String manualFingerprint(LocalDateTime begin, LocalDateTime end) {
        return props.getVehicle().getMqtt().getPlateType() + "|"
                + DATETIME.format(begin) + "|" + DATETIME.format(end);
    }

    /** 直接发一段原始报文（协议探测/联调用）。 */
    public Map<String, Object> publishRaw(String deviceSn, String payload) {
        if (payload == null || payload.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "报文不能为空");
        }
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "原始报文");
        return result("RAW", deviceSn, "", payload);
    }

    /* ---------------- 相机 → 平台 ---------------- */

    /** 上行：先留痕，再尽力解析车牌并落车辆通行记录。 */
    void onUpload(String topic, String payload) {
        String deviceSn = extractDeviceSn(topic);
        String command = extractText(payload, "command");
        if ("Rtd".equalsIgnoreCase(command)) {
            // 5 秒一条心跳，写日志表会把库撑爆（每天 3 万+ 行），只打 debug；
            // 但要顺带刷新「在线状态/内网 IP」，否则设备列表一直显示离线（限流 1 分钟一次）
            log.debug("车闸心跳 device={}", deviceSn);
            touchQuietly(deviceSn);
            return;
        }
        String plate = extractPlate(payload);
        if (plate == null && "Image".equalsIgnoreCase(command)) {
            log.debug("车闸图片上报（无车牌）device={}", deviceSn);
            return;
        }
        String message;
        if ("Conn".equalsIgnoreCase(command)) {
            Device device = registerQuietly(deviceSn, extractDeviceIp(payload));
            message = "设备上线（" + (device == null ? "未登记门点" : "通道=" + device.getChannel()
                    + "，门点=" + (device.getGateId() == null ? "待分配" : device.getGateId())) + "）";
            sideChannel.submit(() -> {
                configQuietly(deviceSn);
                syncQuietly(deviceSn, device == null ? null : device.getGateId());
            });
        } else if (plate == null) {
            message = describeWithoutPlate(command, payload);
            if (message.startsWith("下行回执：")) {
                String requestId = extractText(payload, "requestId");
                PendingOp pending = requestId == null ? null : pendingOps.remove(pendingKey(deviceSn, requestId));
                if (message.startsWith("下行回执：失败")) {
                    // 相机拒绝了下行（如固件不支持该命令 / "White name list process busy."）：
                    // 只回滚「这条回执对应的车牌」，下一轮定时任务把它们当「没下发」重推。
                    // 不能像以前那样整表清空——一台相机一个 busy 就把 14 条全清掉，
                    // 下一轮又整批灌回去，相机继续 busy，形成永远收敛不了的重推风暴
                    // （现场 2026-12-08 出口相机就这样，累计 5000+ 次拒绝、列表一直 0 辆）。
                    log.warn("车闸下行被相机拒绝 device={} {} raw={}", deviceSn, message, payload);
                    if (pending == null) {
                        log.warn("设备 {} 失败回执没有对应的车牌记录（requestId={}），不回滚整表", deviceSn, requestId);
                    } else {
                        final PendingOp target = pending;
                        final String reason = message;
                        sideChannel.submit(() -> rollback(target, reason));
                    }
                }
            }
        } else {
            try {
                Device device = deviceSn == null ? null : deviceService.resolveOrRegister(deviceSn, null);
                Long gateId = device == null ? null : device.getGateId();
                int direction = device == null ? 1 : device.getDirection();
                VehicleAccessService.Decision decision = accessService.judge(plate, gateId, LocalDateTime.now());
                // 事件时间优先用相机上报的 triggT/imgT：离线补传时按“补传时刻”入库会把记录算到错误的日期
                LocalDateTime eventTime = eventTimeOf(payload);
                accessService.record(eventUuidOf(payload), deviceSn, gateId, plate, direction, eventTime,
                        confidenceOf(payload), decision, photoBase64Of(payload), extractPhotoUrl(payload),
                        stripPhotoBase64(payload, photoBase64Of(payload)));
                message = plate + " 判定=" + (decision.allowed() ? "放行" : "拒绝") + "：" + decision.reason();
            } catch (Exception e) {
                message = "落库失败：" + e.getMessage();
            }
        }
        try {
            logRepository.save("UP", deviceSn, topic, payload, message);
        } catch (Exception e) {
            log.warn("车闸上行日志写入失败 device={}：{}", deviceSn, e.getMessage());
        }
        log.debug("车闸上行 topic={} device={} plate={} msg={}", topic, deviceSn, plate, message);
    }

    /** 设备上线时下发配置（回执 + 离线补传 + 放行规则 + 图片上传方式）；失败只记日志，不影响上行处理。 */
    private void configQuietly(String deviceSn) {
        try {
            applyConfig(deviceSn);
            String extra = "";
            if (props.getVehicle().getMqtt().isPushPassRule()) {
                applyPassRule(deviceSn);
                extra = " + 放行规则";
            }
            if (props.getVehicle().getMqtt().isImageBase64()) {
                applyImageBase64(deviceSn);
                extra += " + 图片BASE64";
            }
            log.info("设备 {} 上线，已下发配置（回执 + 离线结果补传{}）", deviceSn, extra);
        } catch (Exception e) {
            log.warn("设备 {} 配置下发失败：{}", deviceSn, e.getMessage());
        }
    }

    /**
     * 让相机把抓拍图以 BASE64 随识别结果回传（不再依赖云 OSS），见协议 §4.4.1。
     *
     * <p>现场相机的 OSS 是厂商的测试桶，实测上报的图片链接 404；改成 BASE64 后由平台自己存 MinIO，
     * 图片链接由我们的服务提供，换机器/换现场都不用再配第三方存储。
     */
    public Map<String, Object> applyImageBase64(String deviceSn) {
        String payload = fill(IMAGE_BASE64, envelopeValues(deviceSn, Map.of()));
        gateway.publish(deviceSn, payload);
        logRepository.save("DOWN", deviceSn, topicOf(deviceSn), payload, "配置：抓拍图走 MQTT BASE64 回传");
        return result("IMAGE_CONFIG", deviceSn, "", payload);
    }

    /** 相机上线时登记/刷新设备档案（「设备管理 → 车闸相机」才看得到它和心跳）。 */
    private Device registerQuietly(String deviceSn, String ip) {
        try {
            return deviceService.resolveOrRegister(deviceSn, ip);
        } catch (Exception e) {
            log.warn("设备登记失败 sn={}：{}", deviceSn, e.getMessage());
            return null;
        }
    }

    /**
     * 心跳顺带刷新在线状态；限流 1 分钟一次，避免每 5 秒一条把库写满。
     */
    private void touchQuietly(String deviceSn) {
        if (deviceSn == null || deviceSn.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastTouch.get(deviceSn);
        if (last != null && now - last < 60_000L) {
            return;
        }
        lastTouch.put(deviceSn, now);
        try {
            deviceService.touch(deviceSn, null);
        } catch (Exception e) {
            log.debug("刷新设备在线状态失败 sn={}：{}", deviceSn, e.getMessage());
        }
    }

    /** 相机 `Conn` 上行里带 `devIP~192.168.1.4`，拿它当设备档案的内网 IP。 */
    private static String extractDeviceIp(String payload) {
        if (payload == null) {
            return null;
        }
        Matcher matcher = DEVICE_IP.matcher(payload);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 相机上线后把车牌清单对齐一次（断网期间平台改过的也能追上）。 */
    private void syncQuietly(String deviceSn, Long gateId) {
        try {
            // 相机重连可能是「恢复出厂 / 清过白名单」之后：先把对账状态清掉，强制全量重推，
            // 否则指纹没变会被判成「已下发」，相机里其实是空的。
            stateRepository.removeDevice(deviceSn);
            log.info("设备 {} 上线对齐车牌（强制全量重推）：{}", deviceSn, syncDevicePlates(deviceSn, gateId));
        } catch (Exception e) {
            log.warn("设备 {} 上线对齐车牌失败：{}", deviceSn, e.getMessage());
        }
    }

    /** 相机以 BASE64 回传的抓拍图（大图优先，其次小图）；走阿里云 OSS 模式时这两个字段是空的。 */
    static String photoBase64Of(String payload) {
        String big = extractText(payload, "picNFile");
        if (big != null && !big.isBlank()) {
            return big;
        }
        String small = extractText(payload, "picMinFile");
        return small == null || small.isBlank() ? null : small;
    }

    /** 原始报文入库前把 BASE64 抠掉：一张图几百 KB，整段塞进 raw_json 会把库撑爆。 */
    static String stripPhotoBase64(String payload, String base64) {
        if (payload == null || base64 == null || base64.isBlank()) {
            return payload;
        }
        return payload.replace(base64, "");
    }

    /** 相机上报的抓拍图外链（大图优先，其次小图）。 */
    private static String extractPhotoUrl(String payload) {
        String url = extractText(payload, "picN_full");
        if (url == null || url.isBlank()) {
            url = extractText(payload, "picMin_full");
        }
        return url == null || url.isBlank() ? null : url;
    }

    private static Integer extractInt(String payload, String field) {
        String text = extractText(payload, field);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return (int) Double.parseDouble(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 相机给的置信度是 0-1000（`confid`），库里统一按 0-100 存（和行人侧的 score 口径一致）。
     *
     * <p>个别固件/第三方把字段叫 `confidence` 且直接给百分比，这里兼容取值：`confidence` 不超过 100
     * 就当作已经是百分比，超过再按 0-1000 折算。
     */
    static Integer confidenceOf(String payload) {
        Integer raw = extractInt(payload, "confid");
        boolean alreadyPercent = false;
        if (raw == null) {
            raw = extractInt(payload, "confidence");
            alreadyPercent = raw != null && raw <= 100;
        }
        if (raw == null) {
            return null;
        }
        int value = alreadyPercent ? raw : Math.round(raw / 10.0f);
        return Math.max(0, Math.min(100, value));
    }

    /**
     * 事件时间：优先相机上报的 `triggT`（yyyy-MM-dd HH:mm:ss），其次 `imgT`（yyyyMMddHHmmss）。
     *
     * <p>相机开启离线补传后，恢复网络时会补发几小时前的记录；如果按"补传时刻"入库，
     * 跨零点/跨天的记录就会算错日期。相机时钟也不一定准，超前 5 分钟或早于 7 天的直接回落服务器时间。
     */
    static LocalDateTime eventTimeOf(String payload) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime parsed = parseDateTime(extractText(payload, "triggT"));
        if (parsed == null) {
            parsed = parseCompactDateTime(extractText(payload, "imgT"));
        }
        if (parsed == null) {
            return now;
        }
        if (parsed.isAfter(now.plusMinutes(5)) || parsed.isBefore(now.minusDays(7))) {
            return now;
        }
        return parsed;
    }

    /**
     * 事件幂等键：相机 QoS1 重传同一条结果时 `guid` 不变，用它做唯一键就能去重；没有 guid 才用随机值。
     */
    static String eventUuidOf(String payload) {
        String guid = extractText(payload, "guid");
        if (guid != null && !guid.isBlank()) {
            String value = "MQTT-" + guid.trim().toUpperCase();
            return value.length() <= 80 ? value : value.substring(0, 80);
        }
        return "MQTT" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    private static LocalDateTime parseDateTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.trim().replace('T', ' ').replace('/', '-');
        try {
            return LocalDateTime.parse(value, DATETIME);
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDateTime parseCompactDateTime(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        if (value.length() != 14 || !value.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, COMPACT_DATETIME);
        } catch (Exception e) {
            return null;
        }
    }

    /** 心跳/图片/回执这类非识别报文，日志里给个人话，不要一律写「未解析出车牌」。 */
    private static String describeWithoutPlate(String command, String payload) {
        String errCode = extractText(payload, "errCode");
        if (errCode != null) {
            if ("0".equals(errCode.trim())) {
                return "下行回执：成功";
            }
            String errInfo = extractText(payload, "errInfo");
            return "下行回执：失败 errCode=" + errCode
                    + (errInfo == null || errInfo.isBlank() ? "" : " " + errInfo);
        }
        if (command == null || command.isBlank()) {
            return "未解析出车牌（仅留痕）";
        }
        return switch (command) {
            case "Rtd" -> "心跳";
            case "Conn" -> "设备上线";
            case "Image" -> "图片上报（无车牌）";
            case "Result", "BackResult", "ResultVideo" -> payload != null && payload.contains("已加密")
                    ? "识别结果的车牌已加密（carNO 为密文），需在相机上关闭车牌加密或配置密钥"
                    : "识别结果但未解析出车牌";
            default -> "未解析出车牌（命令 " + command + "）";
        };
    }

    /* ---------------- 查询 ---------------- */

    public Map<String, Object> status() {
        Map<String, Object> view = new LinkedHashMap<>(gateway.status());
        AppProperties.Vehicle.Mqtt cfg = props.getVehicle().getMqtt();
        view.put("addTemplate", template(cfg.getAddTemplate(), DEFAULT_ADD));
        view.put("deleteTemplate", template(cfg.getDeleteTemplate(), DEFAULT_DELETE));
        view.put("importTemplate", template(cfg.getImportTemplate(), DEFAULT_IMPORT));
        view.put("plateType", cfg.getPlateType());
        return view;
    }

    public List<Map<String, Object>> recentLogs(int limit) {
        return logRepository.recent(Math.min(Math.max(limit, 1), 200));
    }

    public void clearLogs() {
        logRepository.clear();
    }

    public Map<String, Object> reconnect() {
        return gateway.reconnect();
    }

    /* ---------------- 内部 ---------------- */

    private Map<String, Object> result(String action, String deviceSn, String plate, String payload) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("action", action);
        view.put("deviceSn", deviceSn);
        view.put("plateNo", plate);
        view.put("topic", topicOf(deviceSn));
        view.put("payload", payload);
        view.put("connected", gateway.isConnected());
        return view;
    }

    private String topicOf(String deviceSn) {
        return props.getVehicle().getMqtt().getDownloadTopicPrefix() + deviceSn;
    }

    private static String template(String configured, String fallback) {
        return configured == null || configured.isBlank() ? fallback : configured;
    }

    private static String fill(String template, Map<String, String> values) {
        String result = template;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }

    /** 补齐协议信封的公共字段：sn / requestId / time。 */
    private static Map<String, String> envelopeValues(String deviceSn, Map<String, String> values) {
        Map<String, String> all = new LinkedHashMap<>(values);
        all.put("sn", deviceSn);
        all.put("requestId", String.valueOf(REQUEST_SEQ.incrementAndGet()));
        all.put("time", DATETIME.format(LocalDateTime.now()));
        return all;
    }

    /** 一条 CarInfo（已按信封要求把引号转义，直接拼进 data 字符串里）。 */
    private static String carInfo(String plateNo, int type, LocalDateTime end) {
        return "{\\\"plate\\\":\\\"" + VehicleAccessService.normalize(plateNo) + "\\\",\\\"type\\\":" + type
                + ",\\\"time\\\":\\\"" + DATE.format(end) + "\\\"}";
    }

    /** 从 {@code upload/COPCM-E10-xxx} 里取设备 SN。 */
    private static String extractDeviceSn(String topic) {
        if (topic == null) {
            return null;
        }
        int idx = topic.lastIndexOf('/');
        return idx >= 0 && idx < topic.length() - 1 ? topic.substring(idx + 1) : topic;
    }

    /** 尽力从报文里取车牌：{@code data} 可能是对象，也可能是被转义的 JSON 字符串。 */
    private static String extractPlate(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(payload);
            String plate = plateOf(node);
            if (plate != null) {
                return plate;
            }
            JsonNode data = node.path("data");
            if (data.isTextual()) {
                try {
                    plate = plateOf(MAPPER.readTree(data.asText()));
                } catch (Exception ignored) {
                    // data 不是 JSON，继续走正则兜底
                }
                if (plate != null) {
                    return plate;
                }
            }
        } catch (Exception ignored) {
            // 非 JSON，走正则
        }
        Matcher matcher = PLATE_PATTERN.matcher(payload.toUpperCase());
        return matcher.find() ? matcher.group() : null;
    }

    private static String plateOf(JsonNode node) {
        if (node == null || !node.isContainerNode()) {
            return null;
        }
        if (node.isObject()) {
            for (String field : new String[]{"carNO", "plateNumber", "plateNo", "plate", "license", "carNo", "carNumber"}) {
                JsonNode value = node.get(field);
                if (value != null && !value.asText("").isBlank()) {
                    return VehicleAccessService.normalize(value.asText());
                }
            }
        }
        for (JsonNode child : node) {
            String plate = plateOf(child);
            if (plate != null) {
                return plate;
            }
        }
        return null;
    }

    private static String extractText(String payload, String field) {
        try {
            JsonNode node = MAPPER.readTree(payload);
            JsonNode value = node.get(field);
            if (value != null && !value.isNull()) {
                return value.asText("");
            }
            JsonNode data = node.path("data");
            if (data.isTextual()) {
                JsonNode inner = MAPPER.readTree(data.asText()).get(field);
                if (inner != null && !inner.isNull()) {
                    return inner.asText("");
                }
            }
        } catch (Exception e) {
            // 非 JSON，忽略
        }
        return null;
    }
}
