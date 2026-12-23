package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveMissingFieldsTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void readsPerFileMissingFromPythonResult() {
        String resultJson = "{\"file_missing\":["
                + "{\"index\":1,\"label\":\"文件1\",\"name\":\"测试\\\\购书清单.pdf\","
                + "\"display_name\":\"购书清单.pdf\",\"missing\":[\"项目代码\",\"取得日期\"]},"
                + "{\"index\":2,\"label\":\"文件2\",\"name\":\"测试\\\\合同.docx\","
                + "\"display_name\":\"合同.docx\",\"missing\":[\"管理部门\"]}]}";
        List<ArchiveMissingFields.FileMissing> files =
                ArchiveMissingFields.fileMissing(json, resultJson);
        assertThat(files).hasSize(2);
        assertThat(files.get(0).label()).isEqualTo("文件1");
        assertThat(files.get(0).displayName()).isEqualTo("购书清单.pdf");
        assertThat(files.get(0).missing()).containsExactly("项目代码", "取得日期");
    }

    @Test
    void formatsMultiFilePromptWithFileNumbers() {
        List<ArchiveMissingFields.FileMissing> files = List.of(
                new ArchiveMissingFields.FileMissing(1, "文件1", "测试\\购书清单.pdf",
                        "购书清单.pdf", List.of("项目代码", "取得日期")),
                new ArchiveMissingFields.FileMissing(2, "文件2", "测试\\合同.docx",
                        "合同.docx", List.of("管理部门", "管理人"))
        );
        String text = ArchiveMissingFields.formatMultiPrompt(files, "测试学校");
        assertThat(text).contains("【文件1】购书清单.pdf", "【文件2】合同.docx");
        assertThat(text).contains("文件1：项目代码=xxx，取得日期=xxx");
        assertThat(text).contains("文件2：管理部门=xxx，管理人=xxx");
        assertThat(text).contains("检测到 2 个文件需要补充");
    }
}
