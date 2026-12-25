package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArchivePartialParseFailureTest {
    @Test
    void listsFailedFilesWhenOtherFilesWereRecognized() throws Exception {
        String result = """
                {"total_items":3,"files":[
                  {"name":"测试/采购食堂设施设备合同.docx","status":"ok","rows_count":4},
                  {"name":"测试/购书清单.pdf","status":"error","reason":"模型识别失败：模型没有返回 JSON"}
                ]}
                """;
        String reason = WeComArchiveFileService.partialFileFailureReason(new ObjectMapper().readTree(result));
        assertThat(reason).contains("购书清单.pdf");
        assertThat(reason).contains("模型识别失败");
        assertThat(reason).doesNotContain("采购食堂设施设备合同.docx");
    }

    @Test
    void returnsEmptyWhenEveryFileWasRecognized() throws Exception {
        String result = """
                {"total_items":3,"files":[
                  {"name":"清单.pdf","status":"ok","rows_count":3}
                ]}
                """;
        assertThat(WeComArchiveFileService.partialFileFailureReason(new ObjectMapper().readTree(result))).isEmpty();
    }
}
