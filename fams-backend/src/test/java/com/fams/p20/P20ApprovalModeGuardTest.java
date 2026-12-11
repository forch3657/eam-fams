package com.fams.p20;

import com.fams.common.ApiException;
import com.fams.engine.GenericService;
import com.fams.module.approval.ApprovalModeGuard;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 审批模式四态解析验收（P1）：
 * - 仅内部开 → INTERNAL；
 * - 柳讯开（内部可开可关）→ LIUXUN，柳讯优先；
 * - 两个都关 → NONE；
 * - 参数缺失 → 内部开、柳讯关；
 * - P1 提交路由只放行 INTERNAL，非内部模式明确拦截，避免静默走内置 WF。
 */
class P20ApprovalModeGuardTest {

    @Test
    void internalOnlyResolvesInternal() {
        assertEquals(ApprovalModeGuard.Mode.INTERNAL,
                ApprovalModeGuard.resolve(true, false));
    }

    @Test
    void liuxunOnlyResolvesLiuxun() {
        assertEquals(ApprovalModeGuard.Mode.LIUXUN,
                ApprovalModeGuard.resolve(false, true));
    }

    @Test
    void bothOnResolvesLiuxunPriority() {
        assertEquals(ApprovalModeGuard.Mode.LIUXUN,
                ApprovalModeGuard.resolve(true, true));
    }

    @Test
    void bothOffResolvesNone() {
        assertEquals(ApprovalModeGuard.Mode.NONE,
                ApprovalModeGuard.resolve(false, false));
    }

    @Test
    void readsParamsAndDefaultsInternalWhenMissing() {
        GenericService service = mock(GenericService.class);
        when(service.list(anyString(), any())).thenReturn(new ArrayList<>());
        ApprovalModeGuard guard = new ApprovalModeGuard(service);
        assertEquals(ApprovalModeGuard.Mode.INTERNAL, guard.currentMode());
        assertDoesNotThrow(guard::assertSubmittable);
    }

    @Test
    void readsBothOffResolvesNoneAndBlocksP1Submit() {
        GenericService service = mock(GenericService.class);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(param(ApprovalModeGuard.PARAM_INTERNAL, "false"));
        rows.add(param(ApprovalModeGuard.PARAM_LIUXUN, "false"));
        when(service.list(anyString(), any())).thenReturn(rows);
        ApprovalModeGuard guard = new ApprovalModeGuard(service);
        assertEquals(ApprovalModeGuard.Mode.NONE, guard.currentMode());

        ApiException e = assertThrows(ApiException.class, guard::assertSubmittable);
        assertEquals(400, e.getCode());
        org.junit.jupiter.api.Assertions.assertTrue(e.getMessage().contains("尚未启用提交路由"));
    }

    @Test
    void readsLiuxunPriorityAndBlocksP1Submit() {
        GenericService service = mock(GenericService.class);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(param(ApprovalModeGuard.PARAM_INTERNAL, "true"));
        rows.add(param(ApprovalModeGuard.PARAM_LIUXUN, "true"));
        when(service.list(anyString(), any())).thenReturn(rows);
        ApprovalModeGuard guard = new ApprovalModeGuard(service);
        assertEquals(ApprovalModeGuard.Mode.LIUXUN, guard.currentMode());

        ApiException e = assertThrows(ApiException.class, guard::assertSubmittable);
        assertEquals(400, e.getCode());
        org.junit.jupiter.api.Assertions.assertTrue(e.getMessage().contains("尚未启用提交路由"));
    }

    private static Map<String, Object> param(String key, String value) {
        Map<String, Object> row = new HashMap<>();
        row.put("key", key);
        row.put("value", value);
        return row;
    }
}
