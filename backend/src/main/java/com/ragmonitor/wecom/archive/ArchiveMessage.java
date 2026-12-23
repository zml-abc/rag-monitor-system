package com.ragmonitor.wecom.archive;

import java.time.LocalDateTime;

/** 解密后的一条会话存档消息（只保存群消息，或按配置包含单聊）。 */
public record ArchiveMessage(
        String msgId,
        long seq,
        String roomId,
        String senderId,
        String msgType,
        String action,
        LocalDateTime msgTime,
        String rawJson
) {
}
