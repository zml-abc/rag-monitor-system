package com.ragmonitor.wecom.archive;

import java.time.LocalDateTime;

/**
 * 群文件接入判定：
 * 1. 本次启动之后的新文件自动解析；
 * 2. 本机第一次启动前的旧文件忽略；
 * 3. 同一台电脑停机后再启动时，启动前尚未处理的文件进入人工队列。
 */
final class ArchiveFileIntakePolicy {
    enum Decision { AUTO, HOLD, IGNORE }

    private ArchiveFileIntakePolicy() {
    }

    static Decision decide(LocalDateTime messageTime, LocalDateTime startedAt, LocalDateTime lastAliveAt) {
        return decide(messageTime, startedAt, lastAliveAt, startedAt);
    }

    static Decision decide(LocalDateTime messageTime, LocalDateTime startedAt, LocalDateTime lastAliveAt,
                           LocalDateTime discoveredAt) {
        LocalDateTime reference = messageTime != null ? messageTime : discoveredAt;
        if (startedAt == null || reference == null || !reference.isBefore(startedAt)) {
            return Decision.AUTO;
        }
        return lastAliveAt == null ? Decision.IGNORE : Decision.HOLD;
    }

    static boolean shouldIgnoreSupplement(LocalDateTime messageTime, LocalDateTime startedAt) {
        return startedAt != null && messageTime != null && messageTime.isBefore(startedAt);
    }
}
