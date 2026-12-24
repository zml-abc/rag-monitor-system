package com.ragmonitor.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class WeComArchiveSettingsTest {
    @Test
    void resolvesProjectRelativePathsAndAcceptsInlinePrivateKey() {
        WeComArchiveSettings settings = new WeComArchiveSettings(
                true, "corp", "secret",
                "tools/private.pem", "", 1,
                "tools/sdk/WeWorkFinanceSdk", "", "", "",
                5000, 200, 10, 20,
                "", false, "", "http://127.0.0.1:8000",
                "backend/runtime/archive-files", false, false, 10, 30);

        assertThat(Path.of(settings.privateKeyPath()).isAbsolute()).isTrue();
        assertThat(settings.privateKeyPath()).endsWith(Path.of("tools", "private.pem").toString());
        assertThat(Path.of(settings.sdkLibraryPath()).isAbsolute()).isTrue();
        assertThat(settings.sdkLibraryPath()).endsWith(Path.of("tools", "sdk", "WeWorkFinanceSdk").toString());
        assertThat(settings.fileDir()).endsWith(Path.of("backend", "runtime", "archive-files").toString());
        assertThat(settings.configured()).isTrue();
        assertThat(settings.notifyMaxAgeMinutes()).isEqualTo(10);
        assertThat(settings.notifyDedupMinutes()).isEqualTo(30);

        WeComArchiveSettings inlineKey = new WeComArchiveSettings(
                true, "corp", "secret",
                "", "ZHVtbXk=", 1,
                "tools/sdk/WeWorkFinanceSdk", "", "", "",
                5000, 200, 10, 20,
                "", false, "", "http://127.0.0.1:8000",
                "backend/runtime/archive-files", false, false, 0, 0);
        assertThat(inlineKey.configured()).isTrue();
        assertThat(inlineKey.notifyMaxAgeMinutes()).isZero();
        assertThat(inlineKey.notifyDedupMinutes()).isZero();
    }
}
