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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 审批方式双开关守卫验收（柳讯审批对接前置能力）：
 * - 双开关至少一个为 true；
 * - 柳讯开关开但对接未就绪时拦截；
 * - 参数缺失兜底为内置审批启用。
 */
class P20ApprovalModeGuardTest {

    @Test
    void internalOnlyIsAllowed() {
        assertDoesNotThrow(() -> ApprovalModeGuard.assertSubmittable(true, false, false));
    }

    @Test
    void bothOffIsRejected() {
        ApiException e = assertThrows(ApiException.class,
                () -> ApprovalModeGuard.assertSubmittable(false, false, false));
        assertEquals(400, e.getCode());
        org.junit.jupiter.api.Assertions.assertTrue(e.getMessage().contains("至少启用一种审批方式"));
    }

    @Test
    void liuxunOnButNotReadyIsRejected() {
        ApiException e = assertThrows(ApiException.class,
                () -> ApprovalModeGuard.assertSubmittable(false, true, false));
        assertEquals(400, e.getCode());
        org.junit.jupiter.api.Assertions.assertTrue(e.getMessage().contains("柳讯审批对接尚未启用"));
    }

    @Test
    void liuxunOnAndReadyIsAllowed() {
        assertDoesNotThrow(() -> ApprovalModeGuard.assertSubmittable(false, true, true));
    }

    @Test
    void bothOnWithReadyUsesLiuxunAllowed() {
        assertDoesNotThrow(() -> ApprovalModeGuard.assertSubmittable(true, true, true));
    }

    @Test
    void readsParamsAndDefaultsInternalWhenMissing() {
        GenericService service = mock(GenericService.class);
        when(service.list(anyString(), any())).thenReturn(new ArrayList<>());
        ApprovalModeGuard guard = new ApprovalModeGuard(service);
        // 参数为空：默认内部审批开、柳讯关 → 可提交
        assertDoesNotThrow(() -> guard.assertSubmittable());
    }

    @Test
    void readsBothOffFromParamsAndRejects() {
        GenericService service = mock(GenericService.class);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(param(ApprovalModeGuard.PARAM_INTERNAL, "false"));
        rows.add(param(ApprovalModeGuard.PARAM_LIUXUN, "false"));
        when(service.list(anyString(), any())).thenReturn(rows);
        ApprovalModeGuard guard = new ApprovalModeGuard(service);
        assertThrows(ApiException.class, () -> guard.assertSubmittable());
    }

    private static Map<String, Object> param(String key, String value) {
        Map<String, Object> row = new HashMap<>();
        row.put("key", key);
        row.put("value", value);
        return row;
    }
}
