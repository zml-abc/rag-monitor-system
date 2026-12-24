package com.ragmonitor.wecom.archive;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.function.Function;

/**
 * 群文件缺项提示的两道保护（只影响群提醒，不影响解析、入库和表单生成）：
 * 1. 历史消息：原始消息时间超过阈值后，只解析、不群提醒，避免积压补拉集中刷屏；
 * 2. 相同文件：同群内相同 MD5 的文件在判重窗口内已经提醒过，不再重复提醒。
 */
final class ArchiveNotifyPolicy {
    private ArchiveNotifyPolicy() {
    }

    /** 优先使用企微消息原始时间，老数据没有该列时退回任务发现时间。 */
    static LocalDateTime referenceTime(LocalDateTime messageTime, LocalDateTime createdAt) {
        return messageTime != null ? messageTime : createdAt;
    }

    /** 是否超过“历史文件”阈值；“超过”按严格大于判断，阈值 <= 0 表示关闭。 */
    static boolean isExpired(LocalDateTime referenceTime, LocalDateTime now, int maxAgeMinutes) {
        if (maxAgeMinutes <= 0 || referenceTime == null || now == null) return false;
        return Duration.between(referenceTime, now).compareTo(Duration.ofMinutes(maxAgeMinutes)) > 0;
    }

    /** 相同文件判重窗口的起点；返回 null 表示不启用重复提醒过滤。 */
    static LocalDateTime duplicateWindowStart(LocalDateTime referenceTime, int dedupMinutes) {
        if (dedupMinutes <= 0 || referenceTime == null) return null;
        return referenceTime.minusMinutes(dedupMinutes);
    }

    static String expiredReason(int maxAgeMinutes) {
        return "历史文件：消息时间已超过 " + maxAgeMinutes + " 分钟，仅解析不发送群提示";
    }

    static String duplicateReason(long previousTaskId, int dedupMinutes) {
        return "相同文件：同群任务 #" + previousTaskId + " 已在 " + dedupMinutes
                + " 分钟内提醒过，本次仅解析不重复提示";
    }

    /**
     * 自动群提醒的统一判定。返回非空字符串表示本轮应跳过并记录该原因；返回 null 表示允许发送。
     * 手动重发（notifyForce=true）无条件返回 null。
     *
     * @param findDuplicateSince 给定判重窗口起点，查同群同 MD5 最近一条已成功提醒的任务 id；没有返回 null
     */
    static String autoSkipReason(ArchiveFileTask task, LocalDateTime now, int maxAgeMinutes, int dedupMinutes,
                                 Function<LocalDateTime, Long> findDuplicateSince) {
        if (task.notifyForce()) return null;
        LocalDateTime reference = referenceTime(task.messageTime(), task.createdAt());
        if (isExpired(reference, now, maxAgeMinutes)) return expiredReason(maxAgeMinutes);
        LocalDateTime since = duplicateWindowStart(reference, dedupMinutes);
        if (since == null) return null;
        Long previous = findDuplicateSince.apply(since);
        return previous == null ? null : duplicateReason(previous, dedupMinutes);
    }
}
