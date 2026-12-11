package com.fams.module.liuxun;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 柳讯审批规范载荷 v0.1。
 *
 * <p>手机号确定“人”，companyId/deptId/positionId 确定“以哪个岗位/组织发起”，
 * docType 决定表单和落账路径。每类单据只扩展 items[]，基础字段语义不随单据变化。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LiuxunApprovalPayload {

    @Builder.Default
    private String protocolVersion = "v0.1";

    private String docType;
    private String flowSerialNumber;
    private String localDocCode;
    private String approvalSource;
    private String title;
    private String applicantPhone;
    private String applicantName;
    private String companyId;
    private String companyName;
    private String deptId;
    private String deptName;
    private String positionId;
    private String positionName;
    private String applyDate;
    private String remark;
    private String redirect;

    @Builder.Default
    private List<Map<String, Object>> items = new ArrayList<>();

    /** 导出为规范载荷 Map；出站渲染 formData、入站解析后都使用这个结构。 */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("protocolVersion", protocolVersion);
        map.put("docType", docType);
        map.put("flowSerialNumber", flowSerialNumber == null ? "" : flowSerialNumber);
        map.put("localDocCode", localDocCode);
        map.put("approvalSource", approvalSource);
        map.put("title", title);
        map.put("applicantPhone", applicantPhone);
        map.put("applicantName", applicantName);
        map.put("companyId", companyId);
        map.put("companyName", companyName);
        map.put("deptId", deptId);
        map.put("deptName", deptName);
        map.put("positionId", positionId);
        map.put("positionName", positionName);
        map.put("applyDate", applyDate);
        map.put("remark", remark);
        map.put("redirect", redirect == null ? "" : redirect);
        map.put("items", items == null ? new ArrayList<>() : items);
        return map;
    }
}
