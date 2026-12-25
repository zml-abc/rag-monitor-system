package com.ragmonitor.wecom.archive;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveLimitErrorTest {
    @Test
    void detectsFileCountAndSizeLimitMessages() {
        assertThat(WeComArchiveFileService.isArchiveLimitError(
                "压缩包展开后文件过多（301 个，上限 300），请拆分后重试")).isTrue();
        assertThat(WeComArchiveFileService.isArchiveLimitError(
                "压缩包展开后过大（520 MB，上限 500 MB），请拆分后重试")).isTrue();
        assertThat(WeComArchiveFileService.isArchiveLimitError("压缩包解压失败")).isFalse();
    }

    @Test
    void detectsNestedArchiveReminder() {
        assertThat(WeComArchiveFileService.isNestedArchiveError(
                "您好，已收到您发送的压缩包。里面还包含其他压缩包，麻烦您先解压，再重新打包成一个压缩包后发送，谢谢。"))
                .isTrue();
        assertThat(WeComArchiveFileService.isNestedArchiveError("压缩包解压失败")).isFalse();
    }
}
