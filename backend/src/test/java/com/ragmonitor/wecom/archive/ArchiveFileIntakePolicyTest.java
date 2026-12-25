package com.ragmonitor.wecom.archive;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveFileIntakePolicyTest {
    private static final LocalDateTime STARTED = LocalDateTime.of(2026, 12, 24, 18, 0);
    private static final LocalDateTime LAST_ALIVE = LocalDateTime.of(2026, 12, 24, 17, 30);

    @Test
    void firstStartIgnoresFilesSentBeforeStartup() {
        assertThat(ArchiveFileIntakePolicy.decide(STARTED.minusMinutes(5), STARTED, null))
                .isEqualTo(ArchiveFileIntakePolicy.Decision.IGNORE);
    }

    @Test
    void restartHoldsFilesSentWhileProjectWasStopped() {
        assertThat(ArchiveFileIntakePolicy.decide(STARTED.minusMinutes(5), STARTED, LAST_ALIVE))
                .isEqualTo(ArchiveFileIntakePolicy.Decision.HOLD);
    }

    @Test
    void filesSentAfterStartupAreProcessedAutomatically() {
        assertThat(ArchiveFileIntakePolicy.decide(STARTED.plusSeconds(1), STARTED, null))
                .isEqualTo(ArchiveFileIntakePolicy.Decision.AUTO);
        assertThat(ArchiveFileIntakePolicy.decide(STARTED, STARTED, LAST_ALIVE))
                .isEqualTo(ArchiveFileIntakePolicy.Decision.AUTO);
    }

    @Test
    void missingMessageTimeFallsBackToDiscoveryTime() {
        assertThat(ArchiveFileIntakePolicy.decide(null, STARTED, LAST_ALIVE, STARTED.minusMinutes(1)))
                .isEqualTo(ArchiveFileIntakePolicy.Decision.HOLD);
        assertThat(ArchiveFileIntakePolicy.decide(null, STARTED, null, STARTED.plusMinutes(1)))
                .isEqualTo(ArchiveFileIntakePolicy.Decision.AUTO);
    }

    @Test
    void supplementsBeforeStartupAreIgnored() {
        assertThat(ArchiveFileIntakePolicy.shouldIgnoreSupplement(STARTED.minusSeconds(1), STARTED)).isTrue();
        assertThat(ArchiveFileIntakePolicy.shouldIgnoreSupplement(STARTED, STARTED)).isFalse();
        assertThat(ArchiveFileIntakePolicy.shouldIgnoreSupplement(STARTED.plusSeconds(1), STARTED)).isFalse();
    }
}
