package com.ragmonitor.wecom.archive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveSupplementParserTest {

    private static final String ISO = "2026-01-09";

    private static ArchiveSupplementParser.Result parse(String content) {
        return ArchiveSupplementParser.parse(content, List.of("取得/验收日期", "管理部门"));
    }

    @Test
    void acceptsIsoAndSlashAndDotDates() {
        assertThat(parse("取得/验收日期=2026-01-09").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026-1-9").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026/1/9").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026.01.09").fields().get("date")).isEqualTo(ISO);
    }

    @Test
    void acceptsChineseDates() {
        assertThat(parse("取得/验收日期=2026年1月9日").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026年1月9号").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026年01月09日").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026 年 1 月 9 日").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026年1月9日（周五）").fields().get("date")).isEqualTo(ISO);
    }

    @Test
    void acceptsCompactFullWidthAndTimestampForms() {
        assertThat(parse("取得/验收日期=20260109").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期＝２０２６年１月９日").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026-01-09 00:00:00").fields().get("date")).isEqualTo(ISO);
        assertThat(parse("取得/验收日期=2026-01-09T00:00:00+08:00").fields().get("date")).isEqualTo(ISO);
        // 只剩日期一个缺项时，仍兼容“补充：2026年1月9日”这种只填值的写法。
        assertThat(ArchiveSupplementParser.parse("补充：2026年1月9日", List.of("取得/验收日期"))
                .fields().get("date")).isEqualTo(ISO);
    }

    @Test
    void acceptsDateAlongsideOtherFields() {
        ArchiveSupplementParser.Result result = parse(
                "取得/验收日期=2026年1月9日，管理部门=安全办，管理人=张老师，项目代码=4403，存放地点=食堂");
        assertThat(result.errors()).isEmpty();
        assertThat(result.fields()).containsEntry("date", ISO)
                .containsEntry("dept", "安全办")
                .containsEntry("manager", "张老师")
                .containsEntry("project_code", "4403")
                .containsEntry("location", "食堂");
    }

    @Test
    void rejectsInvalidOrNonExistentDates() {
        for (String value : List.of("qwe", "2026年2月30日", "2026-13-01", "2026-01-32", "2026010")) {
            ArchiveSupplementParser.Result result = parse("取得/验收日期=" + value);
            assertThat(result.fields()).doesNotContainKey("date");
            assertThat(result.errors()).anyMatch(error -> error.contains("取得/验收日期格式应如 2026-01-09 或 2026年1月9日"));
        }
    }

    @Test
    void parsesMultiFileReplySections() {
        ArchiveSupplementParser.MultiResult result = ArchiveSupplementParser.parseMultiFile(
                "文件1：项目代码=4403，取得日期=2025-08-19\n"
                        + "文件2：管理部门=总务处，管理人=张三，存放地点=食堂");
        assertThat(result.hasFields()).isTrue();
        assertThat(result.fileFields().get(1))
                .containsEntry("project_code", "4403")
                .containsEntry("date", "2025-08-19");
        assertThat(result.fileFields().get(2))
                .containsEntry("dept", "总务处")
                .containsEntry("manager", "张三")
                .containsEntry("location", "食堂");
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void splitsFileSectionGluedToPreviousFieldValue() {
        ArchiveSupplementParser.MultiResult result = ArchiveSupplementParser.parseMultiFile(
                "文件1取得/验收日期=2026.1.9，管理部门=1，管理人=2，项目代码=3，存放地点=4文件2取得/验收日期=2026.1.9，管理部门=s，管理人=a，项目代码=w，存放地点=d");
        assertThat(result.fileFields().get(1))
                .containsEntry("date", "2026-01-09")
                .containsEntry("dept", "1")
                .containsEntry("manager", "2")
                .containsEntry("project_code", "3")
                .containsEntry("location", "4");
        assertThat(result.fileFields().get(2))
                .containsEntry("date", "2026-01-09")
                .containsEntry("dept", "s")
                .containsEntry("manager", "a")
                .containsEntry("project_code", "w")
                .containsEntry("location", "d");
        assertThat(result.errors()).isEmpty();
        assertThat(ArchiveSupplementParser.hasFileSections(
                "文件1取得/验收日期=2026.1.9，存放地点=4文件2取得/验收日期=2026.1.9")).isTrue();
    }

    @Test
    void splitsGluedFileSectionWhenColonIsPresent() {
        ArchiveSupplementParser.MultiResult result = ArchiveSupplementParser.parseMultiFile(
                "文件1：存放地点=xxx文件2:取得/验收日期=2026.1.9，项目代码=w");
        assertThat(result.fileFields().get(1)).containsEntry("location", "xxx");
        assertThat(result.fileFields().get(2))
                .containsEntry("date", "2026-01-09")
                .containsEntry("project_code", "w");
    }

    @Test
    void keepsLocationValueThatOnlyLooksLikeAFileMarker() {
        ArchiveSupplementParser.MultiResult result = ArchiveSupplementParser.parseMultiFile(
                "文件1：存放地点=教学楼文件2室");
        assertThat(result.fileFields().get(1)).containsEntry("location", "教学楼文件2室");
        assertThat(result.fileFields()).doesNotContainKey(2);
    }

    @Test
    void acceptsSpacedFileNumberAndMultilineFileFields() {
        ArchiveSupplementParser.MultiResult result = ArchiveSupplementParser.parseMultiFile(
                "文件 1：项目代码=4403\n取得日期=2025年8月19日\n"
                        + "文件 2 管理部门=总务处");
        assertThat(result.fileFields().get(1))
                .containsEntry("project_code", "4403")
                .containsEntry("date", "2025-08-19");
        assertThat(result.fileFields().get(2)).containsEntry("dept", "总务处");
    }
}
