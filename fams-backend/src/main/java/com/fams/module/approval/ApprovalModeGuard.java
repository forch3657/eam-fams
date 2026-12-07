package com.fams.module.approval;

import com.fams.common.ApiException;
import com.fams.common.ErrorCode;
import com.fams.engine.GenericService;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 审批方式开关守卫（柳讯审批对接前置能力）。
 *
 * <p>系统参数 {@code sys.approval.internal.enabled} / {@code sys.approval.liuxun.enabled}
 * 控制走内置审批还是柳讯审批。约定：</p>
 * <ul>
 *   <li>两个开关至少一个为 true，不允许全关——否则单据无人审批也能落账；</li>
 *   <li>柳讯审批对接尚未启用（{@link #LIUXUN_READY} 为 false）时，开启柳讯开关提交会拦截，
 *       避免「开了柳讯但实际静默走内置审批」；</li>
 *   <li>参数缺失时按内置审批启用兜底，保证既有流程不受影响。</li>
 * </ul>
 *
 * <p>刻意做成独立组件而非 ApprovalService 内联，便于单测直接构造参数映射验证口径。</p>
 */
@Component
public class ApprovalModeGuard {

    public static final String PARAM_INTERNAL = "sys.approval.internal.enabled";
    public static final String PARAM_LIUXUN = "sys.approval.liuxun.enabled";

    /**
     * 柳讯审批对接是否已启用。对接实现上线前恒为 false；
     * 对接完成后改为读取服务端配置（柳讯推送端点是否可用）。
     */
    static final boolean LIUXUN_READY = false;

    private final GenericService genericService;

    public ApprovalModeGuard(GenericService genericService) {
        this.genericService = genericService;
    }

    /** 提交审批前调用：校验双开关合法且当前审批方式可用。 */
    public void assertSubmittable() {
        Map<String, String> values = readParams();
        boolean internal = enabled(values.get(PARAM_INTERNAL), true);
        boolean liuxun = enabled(values.get(PARAM_LIUXUN), false);
        assertSubmittable(internal, liuxun, LIUXUN_READY);
    }

    /** 纯函数口径，供单测直接验证，不依赖数据库。 */
    public static void assertSubmittable(boolean internal, boolean liuxun, boolean liuxunReady) {
        if (!internal && !liuxun) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "内部审批与柳讯审批不能同时关闭，请至少启用一种审批方式");
        }
        if (liuxun && !liuxunReady) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "柳讯审批对接尚未启用，请先关闭「启用柳讯审批」开关后再提交");
        }
    }

    private Map<String, String> readParams() {
        Map<String, String> values = new HashMap<>();
        try {
            List<Map<String, Object>> rows = genericService.list("system-params", new HashMap<String, String[]>());
            if (rows == null) {
                return values;
            }
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                Object key = row.get("key");
                if (key != null) {
                    values.put(String.valueOf(key), str(row.get("value")));
                }
            }
        } catch (RuntimeException e) {
            // 参数读取失败按缺省处理：内置审批启用、柳讯审批关闭，保持既有行为
        }
        return values;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static boolean enabled(String value, boolean fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        return Boolean.parseBoolean(value);
    }
}
