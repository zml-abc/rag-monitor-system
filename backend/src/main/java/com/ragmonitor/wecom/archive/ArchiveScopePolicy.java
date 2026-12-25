package com.ragmonitor.wecom.archive;

import java.util.List;

/** 按文件名判断群文件是否明确不属于入固资料；折旧、摊销信号优先于清单等入固信号。 */
final class ArchiveScopePolicy {
    static final String OUT_OF_SCOPE_REASON = "不属于入固类，不在解析范围，请自行处理";

    /** 「累计折旧」已包含在「折旧」里。 */
    private static final List<String> OUT_OF_SCOPE_WORDS = List.of("折旧", "摊销");

    private ArchiveScopePolicy() {
    }

    static boolean isOutOfScopeName(String fileName) {
        return fileName != null && OUT_OF_SCOPE_WORDS.stream().anyMatch(fileName::contains);
    }
}
