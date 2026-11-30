package com.fangke.visitor.vehicle.web;

import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.audit.AuditLog;
import com.fangke.visitor.device.model.Device;
import com.fangke.visitor.device.model.PlatePayload;
import com.fangke.visitor.gate.service.GateService;
import com.fangke.visitor.vehicle.model.VehicleEvent;
import com.fangke.visitor.vehicle.cloud.CloudParkingClient;
import com.fangke.visitor.vehicle.cloud.VehiclePlateCloudService;
import com.fangke.visitor.vehicle.repository.VehicleEventRepository;
import com.fangke.visitor.vehicle.mqtt.VehicleMqttPlateStateRepository;
import com.fangke.visitor.vehicle.mqtt.VehicleMqttService;
import com.fangke.visitor.vehicle.service.VehicleDeviceService;
import com.fangke.visitor.vehicle.service.VehiclePlateService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端车辆通行记录（docs/11 §5.12）。
 */
@RestController
@RequestMapping("/api/admin/vehicle")
public class AdminVehicleController {

    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final VehicleEventRepository eventRepository;
    private final GateService gateService;
    private final VehicleDeviceService deviceService;
    private final VehiclePlateService plateService;
    private final VehiclePlateCloudService plateCloudService;
    private final CloudParkingClient cloudClient;
    private final com.fangke.visitor.device.pull.ProbeCapture probeCapture;
    private final com.fangke.visitor.config.AppProperties props;
    private final VehicleMqttPlateStateRepository stateRepository;
    private final VehicleMqttService mqttService;
    private final com.fangke.visitor.storage.StorageService storage;

    public AdminVehicleController(VehicleEventRepository eventRepository, GateService gateService,
                                  VehicleDeviceService deviceService, VehiclePlateService plateService,
                                  VehiclePlateCloudService plateCloudService, CloudParkingClient cloudClient,
                                  com.fangke.visitor.device.pull.ProbeCapture probeCapture,
                                  com.fangke.visitor.config.AppProperties props,
                                  VehicleMqttPlateStateRepository stateRepository,
                                  VehicleMqttService mqttService,
                                  com.fangke.visitor.storage.StorageService storage) {
        this.eventRepository = eventRepository;
        this.gateService = gateService;
        this.deviceService = deviceService;
        this.plateService = plateService;
        this.plateCloudService = plateCloudService;
        this.cloudClient = cloudClient;
        this.probeCapture = probeCapture;
        this.props = props;
        this.stateRepository = stateRepository;
        this.mqttService = mqttService;
        this.storage = storage;
    }

    /**
     * 车闸相机列表（可单独管理，docs/18）。
     *
     * <p>与 {@code /api/admin/device?channel=VEHICLE} 等价，单独开一个口子是为了让
     * 「车闸管理」页面不用关心人行终端。
     */
    @GetMapping("/device")
    public ApiResponse<List<Map<String, Object>>> devices(
            @RequestParam(required = false) Long gateId) {
        List<Map<String, Object>> list = deviceService.list(gateId).stream().map(this::toDeviceView).toList();
        return ApiResponse.ok(list);
    }

    /**
     * 车牌名单快照：员工白名单 + 当天已授权访客（平台侧"应该下发什么"）。
     *
     * <p>带上 {@code deviceSn} 时，额外返回这台相机上的「下发时间 / 回执状态」——
     * 协议没有读名单指令，只能按对账状态表 + 回执日志推断，所以这两个字段是「平台推过什么 + 相机怎么答的」，
     * 不是「相机里到底有什么」。
     */
    @GetMapping("/plate")
    public ApiResponse<Map<String, Object>> plates(@RequestParam(required = false) Long gateId,
                                                   @RequestParam(required = false) String deviceSn) {
        List<PlatePayload> plates = plateService.snapshot(gateId);
        String sn = deviceSn == null || deviceSn.isBlank() ? "" : deviceSn.trim();
        Map<String, LocalDateTime> pushed = sn.isEmpty() ? Map.of() : stateRepository.pushedAt(sn);
        Map<String, Object> lastReply = sn.isEmpty() ? null : mqttService.lastReply(sn);
        LocalDateTime replyAt = lastReply == null ? null : timeOf(lastReply.get("created_at"));
        boolean replyOk = lastReply != null
                && String.valueOf(lastReply.get("message")).startsWith("下行回执：成功");
        List<Map<String, Object>> rows = plates.stream().map(p -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("plateNo", p.plateNo());
            row.put("ownerType", p.ownerType());
            row.put("ownerTypeText", PlatePayload.OWNER_EMPLOYEE.equals(p.ownerType()) ? "员工" : "访客");
            row.put("ownerName", p.ownerName() == null ? "" : p.ownerName());
            row.put("personNo", p.personNo() == null ? "" : p.personNo());
            row.put("validFrom", p.validFrom() == null ? "" : DATETIME.format(p.validFrom()));
            row.put("validTo", p.validTo() == null ? "" : DATETIME.format(p.validTo()));
            row.put("validToText", plateService.validToText(p.validTo()));
            LocalDateTime pushedAt = pushed.get(p.plateNo());
            row.put("pushedAt", pushedAt == null ? "" : DATETIME.format(pushedAt));
            String[] state = mqttState(sn, pushedAt, lastReply, replyAt, replyOk);
            row.put("mqttStatus", state[0]);
            row.put("mqttStatusText", state[1]);
            return row;
        }).toList();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("summary", plateService.countByOwner(plates));
        view.put("gateId", gateId == null ? 0L : gateId);
        view.put("gateName", gateId == null ? "" : gateService.nameOf(gateId));
        view.put("deviceSn", sn);
        view.put("lastReply", lastReply);
        view.put("plates", rows);
        return ApiResponse.ok(view);
    }

    /**
     * 单条车牌的 MQTT 下发状态：{未下发 / 已下发待回执 / 相机已确认 / 回执失败}。
     *
     * <p>回执报文里不带车牌，所以「确认」只能按「这条车牌的下发时间早于最近一次成功回执」来推断。
     */
    private static String[] mqttState(String deviceSn, LocalDateTime pushedAt,
                                      Map<String, Object> lastReply, LocalDateTime replyAt, boolean replyOk) {
        if (deviceSn.isEmpty()) {
            return new String[]{"", ""};
        }
        if (pushedAt == null) {
            return new String[]{"NOT_PUSHED", "未下发"};
        }
        if (lastReply == null) {
            return new String[]{"PUSHED", "已下发（暂无回执）"};
        }
        if (replyAt != null && replyAt.isBefore(pushedAt)) {
            return new String[]{"WAITING", "等待回执"};
        }
        return replyOk
                ? new String[]{"CONFIRMED", "相机已确认"}
                : new String[]{"REJECTED", "回执失败"};
    }

    /** JDBC 取出来的时间列可能是 Timestamp / LocalDateTime，统一成 LocalDateTime。 */
    private static LocalDateTime timeOf(Object value) {
        if (value instanceof LocalDateTime time) {
            return time;
        }
        if (value instanceof java.sql.Timestamp ts) {
            return ts.toLocalDateTime();
        }
        if (value instanceof java.time.OffsetDateTime odt) {
            return odt.toLocalDateTime();
        }
        return null;
    }

    /** 把车牌名单推给车闸相机（预留：厂商协议未接入时返回 PENDING_VENDOR）。 */
    @PostMapping("/plate/sync")
    @AuditLog(module = "VEHICLE", action = "PLATE_SYNC")
    public ApiResponse<VehiclePlateService.SyncResult> syncPlates(
            @RequestParam(required = false) Long gateId) {
        return ApiResponse.ok(plateService.sync(gateId));
    }

    /**
     * 车闸车牌下发状态（云端对账快照，docs/19 §3）：已下发到车场的车牌 + 失败原因。
     *
     * <p>与 {@code /plate} 的区别：{@code /plate} 是「平台期望清单」，这里是「车场实际已收到的」。
     */
    @GetMapping("/plate/push-state")
    public ApiResponse<Map<String, Object>> platePushState() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("enabled", plateCloudService.enabled());
        view.put("configured", plateCloudService.configured());
        view.put("baseUrl", props.getVehicle().getCloud().getBaseUrl());
        view.put("parkId", props.getVehicle().getCloud().getParkId());
        view.put("channelId", props.getVehicle().getCloud().getChannelId());
        view.put("syncSeconds", props.getVehicle().getCloud().getSyncMs() / 1000);
        view.put("rows", plateCloudService.stateRows());
        return ApiResponse.ok(view);
    }

    private Map<String, Object> toDeviceView(Device d) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", d.getId());
        view.put("deviceSn", d.getDeviceSn());
        view.put("deviceName", d.getDeviceName());
        view.put("model", d.getModel());
        view.put("gateId", d.getGateId());
        view.put("gateName", gateService.nameOf(d.getGateId()));
        view.put("direction", d.getDirection() == null ? 1 : d.getDirection());
        view.put("directionText", d.getDirection() != null && d.getDirection() == 0 ? "出口" : "入口");
        view.put("channel", d.getChannel() == null ? "" : d.getChannel().name());
        view.put("online", d.isFreshOnline(props.getDevice().getPullHeartSeconds()));
        view.put("lastHeartbeat", d.getLastHeartbeat() == null ? "" : DATETIME.format(d.getLastHeartbeat()));
        view.put("remark", d.getRemark() == null ? "" : d.getRemark());
        return view;
    }

    /**
     * 查车场的通道列表（{@code query_channels}）：联调第一步，用来确认出口道闸的 channelId / deviceSN。
     *
     * <p>返回体原样是车场的 `data[]`（channelId / channelName / channelType 1进2出 / deviceSN…）。
     */
    @PostMapping("/plate/query-channels")
    @AuditLog(module = "VEHICLE", action = "QUERY_CHANNELS")
    public ApiResponse<Map<String, Object>> queryChannels() {
        if (!cloudClient.configured()) {
            throw new com.fangke.visitor.common.BusinessException(
                    com.fangke.visitor.common.ErrorCode.PARAM_INVALID,
                    "车场接口未启用或缺少凭据（fangke.vehicle.cloud.*，见 docs/19 §3.1）");
        }
        return ApiResponse.ok(cloudClient.queryChannels());
    }

    /**
     * 车闸/相机协议抓包（docs/19 §7）：最近的原始报文。
     *
     * <p>用法：相机「标准协议(HTTP)」的云平台地址临时指向本服务 → 打开 {@code DEVICE_OPENAPI_PROBE=true}
     * → 车过一辆 → 这里就能看到它到底发了什么，按真实报文适配，不用等厂商文档。
     */
    @GetMapping("/probe")
    public ApiResponse<Map<String, Object>> probe() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("enabled", props.getDevice().isOpenapiProbe());
        view.put("rows", probeCapture.recent());
        return ApiResponse.ok(view);
    }

    /** 清空抓包缓冲（重测前用）。 */
    @DeleteMapping("/probe")
    @AuditLog(module = "VEHICLE", action = "PROBE_CLEAR")
    public ApiResponse<Map<String, Object>> clearProbe() {
        probeCapture.clear();
        return ApiResponse.ok(Map.of("cleared", true));
    }

    /**
     * 车辆通行记录（docs/03 C-124「车辆记录」页签）。
     *
     * <p>{@code ownerType}：1 员工 / 2 访客 / 0 未匹配（车牌不在名单里）；
     * {@code direction}：1 进场 / 0 出场；{@code keyword} 同时匹配车牌、姓名、人员编号。
     */
    @GetMapping("/event")
    public ApiResponse<PageResult<Map<String, Object>>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String plateNo,
            @RequestParam(required = false) Integer ownerType,
            @RequestParam(required = false) Integer direction,
            @RequestParam(required = false) Long gateId,
            @RequestParam(required = false) Integer result,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        VehicleEventRepository.Query query = new VehicleEventRepository.Query(
                from, to, plateNo, ownerType, direction, gateId, result, keyword);
        List<Map<String, Object>> list = eventRepository
                .search(query, (safePage - 1) * safeSize, safeSize)
                .stream().map(this::toView).toList();
        long total = eventRepository.count(query);
        return ApiResponse.ok(PageResult.of(total, safePage, safeSize, list));
    }

    /** 方向文案：0 出场 / 1 进场 / 2 双向设备（协议不区分进出，只能标"双向"）。 */
    static String directionText(int direction) {
        return switch (direction) {
            case 0 -> "出场";
            case 1 -> "进场";
            default -> "双向(未知)";
        };
    }

    private Map<String, Object> toView(VehicleEvent e) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", e.id());
        view.put("plateNo", e.plateNo());
        view.put("gateId", e.gateId() == null ? 0L : e.gateId());
        view.put("gateName", gateService.nameOf(e.gateId()));
        view.put("direction", e.direction());
        view.put("directionText", directionText(e.direction()));
        view.put("eventTime", DATETIME.format(e.eventTime()));
        view.put("confidence", e.confidence() == null ? 0 : e.confidence());
        view.put("matchedType", e.matchedType());
        view.put("matchedTypeText", VehicleEvent.typeText(e.matchedType()));
        view.put("matchedName", e.matchedName() == null ? "" : e.matchedName());
        view.put("personNo", e.personNo() == null ? "" : e.personNo());
        view.put("result", e.resultStatus());
        view.put("resultText", e.resultStatus() == VehicleEvent.RESULT_PASS ? "放行" : "拒绝");
        view.put("failReason", e.failReason() == null ? "" : e.failReason());
        view.put("photoKey", e.photoKey() == null ? "" : e.photoKey());
        view.put("photoUrl", photoUrlOf(e.photoUrl(), e.photoKey()));
        view.put("deviceSn", e.deviceSn() == null ? "" : e.deviceSn());
        return view;
    }

    /** 抓拍图地址：优先相机给的外链（OSS，可能已失效），没有再拿平台自己存的图生成临时链接。 */
    private String photoUrlOf(String photoUrl, String photoKey) {
        if (photoUrl != null && !photoUrl.isBlank()) {
            return photoUrl;
        }
        if (photoKey == null || photoKey.isBlank() || !storage.configured()) {
            return "";
        }
        try {
            return storage.presignGet(photoKey, null);
        } catch (Exception ex) {
            return "";
        }
    }
}
