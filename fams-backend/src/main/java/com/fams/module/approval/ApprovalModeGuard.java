package com.fams.module.approval;

import com.fams.common.ApiException;
import com.fams.common.ErrorCode;
import com.fams.engine.GenericService;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 审批方式守卫（P1 四态模型）。
 *
 * <p>系统参数 {@code sys.approval.internal.enabled} / {@code sys.approval.liuxun.enabled}
 * 映射到三种执行模式：</p>
 * <ul>
 *   <li>仅内部开 → {@link Mode#INTERNAL}</li>
 *   <li>柳讯开（内部可开可关）→ {@link Mode#LIUXUN}，柳讯优先</li>
 *   <li>两个都关 → {@link Mode#NONE}，无需审批</li>
 * </ul>
 *
 * <p>参数缺失时按历史缺省：内部开、柳讯关，保证老库行为不变。</p>
 *
 * <p>P1 阶段只完成模式解析与配置语义；非 INTERNAL 模式的提交路由在 P2 实现。
 * 在 P2 完成前，{@link #assertSubmittable()} 仍会拦截非内部模式，避免配置已改但
 * 服务端静默走内置审批。</p>
 */
@Component
public class ApprovalModeGuard {

    public enum Mode {
        INTERNAL, LIUXUN, NONE
    }

    public static final String PARAM_INTERNAL = "sys.approval.internal.enabled";
    public static final String PARAM_LIUXUN = "sys.approval.liuxun.enabled";

    private final GenericService genericService;

    public ApprovalModeGuard(GenericService genericService) {
        this.genericService = genericService;
    }

    /** 读取系统参数并解析当前审批模式。 */
    public Mode currentMode() {
        Map<String, String> values = readParams();
        return resolve(enabled(values.get(PARAM_INTERNAL), true),
                enabled(values.get(PARAM_LIUXUN), false));
    }

    /** 双开关 → 审批模式。柳讯优先；两个都关=无需审批。 */
    public static Mode resolve(boolean internal, boolean liuxun) {
        if (liuxun) {
            return Mode.LIUXUN;
        }
        return internal ? Mode.INTERNAL : Mode.NONE;
    }

    /**
     * P1 提交守卫：仅放行内部审批。
     *
     * <p>P2 会把 {@link #currentMode()} 的返回值接到提交路由；在那之前不能让
     * LIUXUN/NONE 配置进入旧的内部 WF，否则会出现“配置了柳讯却本地审批完结”。</p>
     */
    public void assertSubmittable() {
        Mode mode = currentMode();
        if (mode != Mode.INTERNAL) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "当前审批模式尚未启用提交路由，请暂使用内部审批");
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
            // 参数读取失败按缺省处理：内部审批启用、柳讯关闭，保持既有行为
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
