package com.ragmonitor.wecom.archive;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveScopePolicyTest {
    @Test
    void depreciationFileNamesAreOutOfScope() {
        assertThat(ArchiveScopePolicy.isOutOfScopeName("2026年12月折旧.zip")).isTrue();
        assertThat(ArchiveScopePolicy.isOutOfScopeName("资产折旧摊销确认(内控导入模板-供参考)明安.xlsx")).isTrue();
        assertThat(ArchiveScopePolicy.isOutOfScopeName("无形资产摊销表.xlsx")).isTrue();
    }

    @Test
    void depreciationWinsOverInventoryWords() {
        assertThat(ArchiveScopePolicy.isOutOfScopeName("固定资产清单及累计折旧.xlsx")).isTrue();
    }

    @Test
    void otherFileNamesStillGoToParsing() {
        assertThat(ArchiveScopePolicy.isOutOfScopeName("测试.zip")).isFalse();
        assertThat(ArchiveScopePolicy.isOutOfScopeName("购书清单.pdf")).isFalse();
        assertThat(ArchiveScopePolicy.isOutOfScopeName("发票.pdf")).isFalse();
        assertThat(ArchiveScopePolicy.isOutOfScopeName("")).isFalse();
        assertThat(ArchiveScopePolicy.isOutOfScopeName(null)).isFalse();
    }
}
