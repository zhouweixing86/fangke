package com.fangke.visitor.broadcast;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.config.AppProperties;
import com.fangke.visitor.device.model.AccessEvent;
import com.fangke.visitor.vehicle.model.VehicleEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 语音播报编排（docs/03 C-132）。 */
class BroadcastServiceTest {

    private AppProperties props;
    private AdminConfigRepository configRepository;
    private BroadcastClient client;
    private BroadcastLogRepository repository;
    private MateNameProvider mateNameProvider;
    private BroadcastService service;

    @BeforeEach
    void setUp() {
        props = new AppProperties();
        props.getBroadcast().setEnabled(true);
        props.getBroadcast().setBaseUrl("http://127.0.0.1:18080");
        props.getBroadcast().setUsername("demo");
        props.getBroadcast().setPassword("demo");
        props.getBroadcast().setDeviceIds("1861");

        configRepository = mock(AdminConfigRepository.class);
        when(configRepository.find(anyString())).thenReturn(Optional.empty());

        client = mock(BroadcastClient.class);
        when(client.config()).thenReturn(props.getBroadcast());
        when(client.deviceCodes()).thenReturn(List.of("6D8A4F1B"));

        repository = mock(BroadcastLogRepository.class);
        when(repository.insertPending(any(BroadcastLog.class))).thenReturn(1L);

        mateNameProvider = mock(MateNameProvider.class);
        when(mateNameProvider.namesOf(anyString())).thenReturn(List.of());

        service = new BroadcastService(client, new BroadcastSettings(props, configRepository), repository,
                mateNameProvider);
    }

    @Test
    @DisplayName("人员进场：按模板播「张三 进入厂区」，成功后回写状态")
    void announcesPersonEntry() {
        service.announcePerson(event("张三", 1, 1));

        verify(client, timeout(3000)).speak("张三 进入厂区");
        verify(repository, timeout(3000)).finish(eq(1L), eq(BroadcastLog.STATUS_OK), any(), any(), any(), any());
    }

    @Test
    @DisplayName("访客带同行人：一次把所有人念出来「张三、李四、王五 进入厂区」")
    void announcesVisitorWithMates() {
        when(mateNameProvider.namesOf("V900001")).thenReturn(List.of("李四", "王五"));

        service.announcePerson(event("张三", "V900001", 1, 1));

        verify(client, timeout(3000)).speak("张三、李四、王五 进入厂区");
    }

    @Test
    @DisplayName("同行人重复 / 本人重复不重复念")
    void dedupesNames() {
        when(mateNameProvider.namesOf("V900002")).thenReturn(List.of("张三", "李四"));

        service.announcePerson(event("张三", "V900002", 1, 1));

        verify(client, timeout(3000)).speak("张三、李四 进入厂区");
    }

    @Test
    @DisplayName("总开关关闭时不登录、不播报、不落记录")
    void skipsWhenDisabled() {
        props.getBroadcast().setEnabled(false);

        service.announcePerson(event("张三", 1, 1));

        verify(client, never()).speak(anyString());
        verify(repository, never()).insertPending(any());
    }

    @Test
    @DisplayName("识别失败 / 人名缺失 不播报")
    void skipsFailedOrAnonymous() {
        service.announcePerson(event("张三", 1, 0));
        service.announcePerson(event(null, 1, 1));

        verify(client, never()).speak(anyString());
    }

    @Test
    @DisplayName("同一个人冷却窗口内只播一次")
    void dedupesWithinCooldown() {
        service.announcePerson(event("李四", 1, 1));
        service.announcePerson(event("李四", 1, 1));

        verify(repository, timeout(3000)).insertPending(any());
        verify(repository, times(1)).insertPending(any());
    }

    @Test
    @DisplayName("车辆离场：用车主的名字播「王五 离开厂区」")
    void announcesVehicleExit() {
        service.announceVehicle(vehicle("王五", "黑A12345", 0));

        verify(client, timeout(3000)).speak("王五 离开厂区");
    }

    @Test
    @DisplayName("车辆未匹配到人 / 被拒绝 不播报")
    void skipsUnmatchedVehicle() {
        service.announceVehicle(vehicle(null, "黑A12345", 1));
        VehicleEvent denied = new VehicleEvent(1L, "u1", "SN1", 1L, "黑A12345", 1, LocalDateTime.now(), 90,
                null, null, "赵六", null, VehicleEvent.RESULT_DENY, "未登记", null, null, null);
        service.announceVehicle(denied);

        verify(client, never()).speak(anyString());
    }

    @Test
    @DisplayName("播报失败按失败落库，不影响通行")
    void marksFailureWhenSpeakFails() {
        doThrow(new BroadcastException("广播系统未受理播报")).when(client).speak(anyString());

        service.announcePerson(event("张三", 1, 1));

        verify(repository, timeout(3000))
                .finish(eq(1L), eq(BroadcastLog.STATUS_FAIL), any(), any(), eq("广播系统未受理播报"), any());
    }

    @Test
    @DisplayName("文案占位符替换：库里配的模板优先于默认值")
    void rendersConfiguredTemplate() {
        when(configRepository.find(BroadcastSettings.KEY_TEMPLATE_IN))
                .thenReturn(Optional.of(new AdminConfigRepository.Row(
                        BroadcastSettings.KEY_TEMPLATE_IN, "欢迎 {姓名} 进入厂区", false, null, null, null)));

        service.announcePerson(event("张三", 1, 1));

        verify(client, timeout(3000)).speak("欢迎 张三 进入厂区");
        assertEquals("欢迎 张三 进入厂区", new BroadcastSettings(props, configRepository).render(true, "张三"));
    }

    private AccessEvent event(String name, int direction, int resultStatus) {
        return event(name, "E000001", direction, resultStatus);
    }

    private AccessEvent event(String name, String personNo, int direction, int resultStatus) {
        return new AccessEvent("evt-" + System.nanoTime(), 1L, "SN1", 1L, direction, LocalDateTime.now(),
                0, personNo, name, "110***********0011", resultStatus, null, null, null,
                false, 0, 1, null);
    }

    private VehicleEvent vehicle(String matchedName, String plate, int direction) {
        return new VehicleEvent(null, "uuid-" + System.nanoTime(), "SN1", 1L, plate, direction,
                LocalDateTime.now(), 95, matchedName == null ? null : VehicleEvent.TYPE_EMPLOYEE, 7L,
                matchedName, "E000007", VehicleEvent.RESULT_PASS, null, null, null, null);
    }
}