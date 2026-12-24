package com.ragmonitor.wecom.archive;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveNotifyPolicyTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 24, 12, 0);

    @Test
    void usesOriginalMessageTimeWhenAvailable() {
        LocalDateTime sent = NOW.minusMinutes(40);
        LocalDateTime discovered = NOW.minusMinutes(1);
        assertThat(ArchiveNotifyPolicy.referenceTime(sent, discovered)).isEqualTo(sent);
        assertThat(ArchiveNotifyPolicy.referenceTime(null, discovered)).isEqualTo(discovered);
    }

    @Test
    void onlyStrictlyOverThresholdIsHistorical() {
        assertThat(ArchiveNotifyPolicy.isExpired(NOW.minusMinutes(10), NOW, 10)).isFalse();
        assertThat(ArchiveNotifyPolicy.isExpired(NOW.minusMinutes(10).minusSeconds(1), NOW, 10)).isTrue();
        assertThat(ArchiveNotifyPolicy.isExpired(NOW.minusDays(2), NOW, 0)).isFalse();
        assertThat(ArchiveNotifyPolicy.isExpired(null, NOW, 10)).isFalse();
    }

    @Test
    void dedupeWindowCanBeDisabled() {
        LocalDateTime current = NOW.minusMinutes(1);
        assertThat(ArchiveNotifyPolicy.duplicateWindowStart(current, 30))
                .isEqualTo(current.minusMinutes(30));
        assertThat(ArchiveNotifyPolicy.duplicateWindowStart(current, 0)).isNull();
        assertThat(ArchiveNotifyPolicy.duplicateWindowStart(null, 30)).isNull();
    }

    @Test
    void reasonsExplainWhyNotificationWasSkipped() {
        assertThat(ArchiveNotifyPolicy.expiredReason(10)).contains("10").contains("仅解析");
        assertThat(ArchiveNotifyPolicy.duplicateReason(78, 30)).contains("#78").contains("30");
    }

    @Test
    void historicalTaskSkipsWithoutLookingUpDuplicates() {
        AtomicBoolean lookedUp = new AtomicBoolean(false);
        String reason = ArchiveNotifyPolicy.autoSkipReason(
                task(NOW.minusMinutes(11), false), NOW, 10, 30, since -> {
                    lookedUp.set(true);
                    return 77L;
                });
        assertThat(reason).contains("10").contains("仅解析");
        assertThat(lookedUp).isFalse();
    }

    @Test
    void duplicateFileSkipsWhenSameGroupWasNotifiedWithinWindow() {
        LocalDateTime messageTime = NOW.minusMinutes(2);
        LocalDateTime[] seenSince = new LocalDateTime[1];
        String reason = ArchiveNotifyPolicy.autoSkipReason(task(messageTime, false), NOW, 10, 30, since -> {
            seenSince[0] = since;
            return 78L;
        });
        assertThat(reason).contains("#78").contains("30");
        assertThat(seenSince[0]).isEqualTo(messageTime.minusMinutes(30));
    }

    @Test
    void freshNonDuplicateIsAllowed() {
        assertThat(ArchiveNotifyPolicy.autoSkipReason(task(NOW.minusMinutes(2), false), NOW, 10, 30,
                since -> null)).isNull();
    }

    @Test
    void manualResendBypassesAllGuards() {
        AtomicBoolean lookedUp = new AtomicBoolean(false);
        assertThat(ArchiveNotifyPolicy.autoSkipReason(task(NOW.minusDays(3), true), NOW, 10, 30, since -> {
            lookedUp.set(true);
            return 78L;
        })).isNull();
        assertThat(lookedUp).isFalse();
    }

    private static ArchiveFileTask task(LocalDateTime messageTime, boolean notifyForce) {
        return new ArchiveFileTask(
                1L, "msg", "room", "测试群", "user", "张三", "发票.pdf", "pdf", 72813L,
                "abc", "sdk", "local.pdf", "form-1", "job-1", "parsed", 100, "解析完成",
                1, "[\"管理人\"]", "管理人", "{}", "", "pending", "", "", notifyForce,
                messageTime, NOW, NOW);
    }
}
