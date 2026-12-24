package com.ragmonitor.wecom.archive;

import java.time.LocalDateTime;

/** 一条群文件消息的自动下载、解析、提示任务。 */
public record ArchiveFileTask(
        Long id,
        String msgId,
        String roomId,
        String groupName,
        String senderId,
        String senderName,
        String fileName,
        String fileExt,
        long fileSize,
        String md5,
        String sdkFileId,
        String localPath,
        String formTaskId,
        String parseJobId,
        String parseStatus,
        int parsePercent,
        String parseStage,
        int itemCount,
        String missingJson,
        String missingText,
        String resultJson,
        String parseError,
        String notifyStatus,
        String notifyError,
        String notifyText,
        boolean notifyForce,
        LocalDateTime messageTime,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
