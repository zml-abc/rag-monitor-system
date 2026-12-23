package com.ragmonitor.wecom;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WeComChatDirectoryTest {
    @Test
    void readsChatNamesFromEnvJson() {
        WeComChatDirectory directory = new WeComChatDirectory(
                "does-not-exist.properties",
                "{\"wrTestChat\":\"测试群\"}",
                new ObjectMapper());

        assertThat(directory.nameOf("wrTestChat")).isEqualTo("测试群");
        assertThat(directory.nameOf("wrUnknown")).isEmpty();
    }
}
