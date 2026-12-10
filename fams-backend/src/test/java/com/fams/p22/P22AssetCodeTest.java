package com.fams.p22;

import com.fams.engine.GenericService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P22 资产编号服务端生成：
 * - 界面新增不传 code 时，服务端按 sys.asset.code.prefix + 年份 + 4 位序号生成；
 * - 柳讯/导入等入口显式传 code 时保持原样；
 * - 全表最大序号 +1，多次生成不重复。
 */
@SpringBootTest
@ActiveProfiles("test")
class P22AssetCodeTest {

    @Autowired GenericService genericService;

    private Map<String, Object> asset(String name, String code) {
        Map<String, Object> m = new HashMap<>();
        if (code != null) m.put("code", code);
        m.put("name", name);
        m.put("category", "ELECTRONIC");
        m.put("companyId", "C1");
        m.put("status", "PENDING_INBOUND");
        m.put("original", 1000);
        m.put("net", 1000);
        return m;
    }

    @Test
    @DisplayName("不传 code 时服务端生成 GD+年份+4位序号，且全局唯一")
    void serverGeneratesAssetCode() {
        Map<String, Object> a = genericService.create("fixed-assets", asset("编号兜底A", null));
        Map<String, Object> b = genericService.create("fixed-assets", asset("编号兜底B", null));
        String prefix = "GD" + LocalDate.now().getYear();
        String codeA = String.valueOf(a.get("code"));
        String codeB = String.valueOf(b.get("code"));
        assertThat(codeA).matches(prefix + "\\d{4}");
        assertThat(codeB).matches(prefix + "\\d{4}");
        assertThat(codeA).isNotEqualTo(codeB);
    }

    @Test
    @DisplayName("显式传 code 时保留原编号，不被服务端覆盖")
    void explicitCodeKept() {
        String code = "P22-KEEP-" + System.nanoTime();
        Map<String, Object> created = genericService.create("fixed-assets", asset("显式编号", code));
        assertThat(created.get("code")).isEqualTo(code);
    }

    @Test
    @DisplayName("库中存在盘盈超长编号时仍能生成，不被 NumberFormatException 打断")
    void historicalLongCodeIgnored() {
        String prefix = "GD" + LocalDate.now().getYear();
        // 盘盈建账历史编号：尾段是毫秒时间戳 + 随机盐，或超长纯数字，均超出 long 范围
        genericService.create("fixed-assets", asset("超长编号A", prefix + System.nanoTime() + "0101"));
        genericService.create("fixed-assets", asset("超长编号B", prefix + "111714315834101019292"));
        Map<String, Object> created = genericService.create("fixed-assets", asset("正常编号", null));
        String code = String.valueOf(created.get("code"));
        assertThat(code).matches(prefix + "\\d{4}");
    }

    @Test
    @DisplayName("库中存在盘盈超长入库单号时，新建入库单仍能生成编号不失败")
    void historicalLongInboundCodeIgnored() {
        String year = String.valueOf(LocalDate.now().getYear());
        Map<String, Object> existing = new HashMap<>();
        // 与盘盈建账一致：RK + 毫秒时间戳 + 盐，尾段可能超长纯数字
        existing.put("code", "RK" + year + "111714315834101019292");
        existing.put("name", "历史超长入库单");
        existing.put("status", "DONE");
        genericService.create("fixed-asset-doc-lists-inbound", existing);

        Map<String, Object> doc = new HashMap<>();
        doc.put("code", "RK" + year + "1000");
        doc.put("name", "新建入库单");
        doc.put("status", "DRAFT");
        Map<String, Object> created = genericService.create("fixed-asset-doc-lists-inbound", doc);
        assertThat(String.valueOf(created.get("code"))).matches("RK" + year + "\\d{4,}");
    }
}
