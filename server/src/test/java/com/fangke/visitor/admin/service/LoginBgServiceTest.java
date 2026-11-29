package com.fangke.visitor.admin.service;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登录页背景图：类型校验、上传后写配置、info 的 configured 判定（docs/03 C-119）。
 */
class LoginBgServiceTest {

    private final AdminConfigRepository repository = mock(AdminConfigRepository.class);
    private final ConfigAdminService configService = mock(ConfigAdminService.class);
    private final StorageService storage = mock(StorageService.class);

    private LoginBgService service() {
        return new LoginBgService(repository, configService, storage);
    }

    @Test
    void 非图片类型直接拒绝() {
        when(storage.configured()).thenReturn(true);
        assertThrows(BusinessException.class, () -> service().upload("text/plain", "aGVsbG8=", 1L));
        assertThrows(BusinessException.class, () -> service().upload(null, "aGVsbG8=", 1L));
    }

    @Test
    void 上传成功后写入配置且key落在login目录() {
        when(storage.configured()).thenReturn(true);
        when(storage.putObject(anyString(), any(), eq("image/png"))).thenReturn("login/bg-x.png");

        service().upload("image/png", "data:image/png;base64,aGVsbG8=", 9L);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storage).putObject(keyCaptor.capture(), any(), eq("image/png"));
        assertTrue(keyCaptor.getValue().startsWith("login/bg-"));
        assertTrue(keyCaptor.getValue().endsWith(".png"));
        ArgumentCaptor<String> valueCaptor = ArgumentCaptor.forClass(String.class);
        verify(configService).save(eq("login.bg"), valueCaptor.capture(), anyString(), eq(9L));
        assertEquals(keyCaptor.getValue(), valueCaptor.getValue());
    }

    @Test
    void 未配置对象存储时给出明确错误() {
        when(storage.configured()).thenReturn(false);
        assertThrows(BusinessException.class, () -> service().upload("image/jpeg", "aGVsbG8=", 1L));
    }

    @Test
    void 没配置背景时info为false且版本为空() {
        when(repository.find("login.bg")).thenReturn(Optional.empty());
        Map<String, Object> info = service().info();
        assertEquals(false, info.get("configured"));
        assertEquals("", info.get("version"));
    }

    @Test
    void 配置了背景时info带版本号() {
        when(repository.find("login.bg")).thenReturn(Optional.of(
                new AdminConfigRepository.Row("login.bg", "login/bg-20261129170000.jpg", false,
                        null, null, null)));
        Map<String, Object> info = service().info();
        assertEquals(true, info.get("configured"));
        assertEquals("20261129170000", info.get("version"));
    }
}
