package com.fams.module.liuxun;

import java.util.Locale;

/**
 * 柳讯流程完成推送的「事件码表」——我方定义、柳讯按此配置（2026-12-14）。
 *
 * <p>事件类型 {@code eventType} 为主判定；数值 {@code status} 为辅，两者一一对应。
 * 柳讯推送模板当前示例固定 status=5（办结），本码表保留 5=办结以兼容；
 * 其余事件给独立数值，请柳讯按本表配置 status 或 eventType（至少带其中一个）。</p>
 *
 * <p>本地动作口径与《柳讯审批双向对接计划与待办》第 3 节一致：
 * 只有办结触发台账落账；撤回保持占用；作废/驳回/终止为终态，只回滚业务、保留审计；
 * 进度类事件不驱动台账。</p>
 */
public enum LiuxunCallbackEvent {

    /** 流程已提交（进度，不驱动台账） */
    FLOW_SUBMITTED("FLOW_SUBMITTED", 1, false, false, "", "进度：流程已提交"),
    /** 节点进入（进度） */
    NODE_ENTER("NODE_ENTER", 2, false, false, "", "进度：节点进入"),
    /** 节点离开（进度） */
    NODE_EXIT("NODE_EXIT", 3, false, false, "", "进度：节点离开"),
    /** 办结 / 通过（唯一触发落账的事件） */
    FLOW_COMPLETED("FLOW_COMPLETED", 5, true, false, "AGREE", "办结：结算已有资产、单据完结"),
    /** 驳回（终态，不落账，释放占用） */
    FLOW_REJECTED("FLOW_REJECTED", 6, false, true, "REJECT", "驳回：单据 REJECTED，不落账"),
    /** 撤回 / 撤销（保持 PROCESSING + holdReason=WITHDRAWN，继续占用） */
    FLOW_WITHDRAWN("FLOW_WITHDRAWN", 7, false, false, "WITHDRAW", "撤回：保持占用，holdReason=WITHDRAWN"),
    /** 作废（终态，业务回滚、保留审计） */
    FLOW_VOIDED("FLOW_VOIDED", 8, false, true, "VOID", "作废：单据 REVOKED，业务回滚"),
    /** 取消办结（撤销办结结论、回退账） */
    FLOW_UNCOMPLETED("FLOW_UNCOMPLETED", 9, false, true, "REVOKE", "取消办结：回退账，单据回 PROCESSING"),
    /** 终止（按作废处理） */
    FLOW_TERMINATED("FLOW_TERMINATED", 10, false, true, "TERMINATE", "终止：按作废处理");

    private final String eventType;
    private final int status;
    private final boolean settleOnThis;   // 是否触发台账结算
    private final boolean terminal;       // 是否终态
    private final String approveResult;   // 对应本地 APPROVE_RESULT（空=进度不写轨迹）
    private final String description;

    LiuxunCallbackEvent(String eventType, int status, boolean settleOnThis,
                        boolean terminal, String approveResult, String description) {
        this.eventType = eventType;
        this.status = status;
        this.settleOnThis = settleOnThis;
        this.terminal = terminal;
        this.approveResult = approveResult;
        this.description = description;
    }

    public String getEventType() { return eventType; }
    public int getStatus() { return status; }
    public boolean isSettleOnThis() { return settleOnThis; }
    public boolean isTerminal() { return terminal; }
    public String getApproveResult() { return approveResult; }
    public String getDescription() { return description; }

    /** 按 eventType 解析（大小写不敏感），未知返回 null。 */
    public static LiuxunCallbackEvent byEventType(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        String v = value.trim().toUpperCase(Locale.ROOT);
        for (LiuxunCallbackEvent e : values()) {
            if (e.eventType.equals(v)) return e;
        }
        return null;
    }

    /** 按数值 status 解析，未知返回 null。 */
    public static LiuxunCallbackEvent byStatus(Object value) {
        if (value == null) return null;
        int code;
        try {
            String s = String.valueOf(value).trim();
            if (s.isEmpty()) return null;
            code = Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return null;
        }
        for (LiuxunCallbackEvent ev : values()) {
            if (ev.status == code) return ev;
        }
        return null;
    }

    /**
     * 优先 eventType、回退 status。两者都没有或都不识别时返回 null（由调用方按兼容策略处理）。
     */
    public static LiuxunCallbackEvent resolve(String eventType, Object status) {
        LiuxunCallbackEvent byType = byEventType(eventType);
        return byType != null ? byType : byStatus(status);
    }
}
