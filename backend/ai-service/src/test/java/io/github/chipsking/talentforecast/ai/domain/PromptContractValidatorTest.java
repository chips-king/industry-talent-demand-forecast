package io.github.chipsking.talentforecast.ai.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Implements: REQ-01, REQ-04, REQ-10, AC-04, AC-10
class PromptContractValidatorTest {

    private final PromptContractValidator validator = new PromptContractValidator(new ObjectMapper());

    @Test
    void t01ShouldAcceptValidThreeCategorySkillsAndValidEmptyResult() {
        String jobTitle = "后端开发工程师";
        String jobDesc = "掌握 Java 编程，使用 Git 管理代码，负责代码审查。";
        String json = """
                {
                  "skills": [
                    {
                      "skillName": "Java 编程",
                      "category": "专业技能",
                      "evidenceField": "jobDescription",
                      "evidence": "掌握 Java 编程"
                    },
                    {
                      "skillName": "Git",
                      "category": "开发工具",
                      "evidenceField": "jobDescription",
                      "evidence": "使用 Git 管理代码"
                    },
                    {
                      "skillName": "代码审查",
                      "category": "工程能力",
                      "evidenceField": "jobDescription",
                      "evidence": "负责代码审查"
                    }
                  ]
                }
                """;
        List<PromptContractValidator.ExtractedSkillItem> parsed = validator.validateSkillExtraction(json, jobTitle, jobDesc);
        assertThat(parsed).hasSize(3);

        List<PromptContractValidator.ExtractedSkillItem> empty = validator.validateSkillExtraction(
                "{\"skills\":[]}", "项目助理", "本岗位工作地点为南京，招聘人数 1 人。");
        assertThat(empty).isEmpty();
    }

    @Test
    void t01ShouldRejectAlteredEvidenceBareTitleDuplicateKeysAndBadCategoryWith502() {
        String title = "Java开发工程师";
        String desc = "熟悉 Spring Boot 框架开发。";

        // Altered evidence -> 502 (T01-03)
        assertThatThrownBy(() -> validator.validateSkillExtraction("""
                {"skills":[{"skillName":"Spring Boot","category":"开发工具","evidenceField":"jobDescription","evidence":"精通Spring Boot"}]}
                """, title, desc))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);

        // Bare job title without explicit requirement context -> 502 (T01-10)
        assertThatThrownBy(() -> validator.validateSkillExtraction("""
                {"skills":[{"skillName":"Java","category":"专业技能","evidenceField":"originalJobName","evidence":"Java开发工程师"}]}
                """, title, desc))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);

        // Title WITH explicit requirement context -> accepted (T01-10)
        List<PromptContractValidator.ExtractedSkillItem> okTitle = validator.validateSkillExtraction("""
                {"skills":[{"skillName":"Python","category":"专业技能","evidenceField":"originalJobName","evidence":"数据工程师（须掌握Python）"}]}
                """, "数据工程师（须掌握Python）", desc);
        assertThat(okTitle).hasSize(1);

        // Duplicate JSON key or bad category or truncated JSON -> 502 (T01-04)
        assertThatThrownBy(() -> validator.validateSkillExtraction(
                "{\"skills\":[],\"skills\":[]}", title, desc))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThatThrownBy(() -> validator.validateSkillExtraction(
                "{\"skills\":[{\"skillName\":\"Spring Boot\",\"category\":\"未知类\",\"evidenceField\":\"jobDescription\",\"evidence\":\"熟悉 Spring Boot 框架开发\"}]}",
                title, desc))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void t02ShouldValidateCandidateMembershipAndLegitimateNull() {
        List<PromptContractValidator.TagCandidate> candidates = List.of(
                new PromptContractValidator.TagCandidate("101", "Git", "开发工具"),
                new PromptContractValidator.TagCandidate("102", "GitHub", "开发工具")
        );

        var ok = validator.validateSkillTagMapping(
                "{\"suggestedSkillId\":\"101\",\"reason\":\"原文明确提及 Git 版本管理。\"}", candidates);
        assertThat(ok.suggestedSkillId()).isEqualTo("101");

        // Legitimate null (T02-03)
        var nullRes = validator.validateSkillTagMapping(
                "{\"suggestedSkillId\":null,\"reason\":\"原文只写有版本控制经验，无法唯一区分候选。\"}", candidates);
        assertThat(nullRes.suggestedSkillId()).isNull();

        // Out-of-candidate ID or extra field -> 502 (T02-04)
        assertThatThrownBy(() -> validator.validateSkillTagMapping(
                "{\"suggestedSkillId\":\"999\",\"reason\":\"不存在的候选\"}", candidates))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void t03ShouldValidateColumnOrderVerbatimHeaderAndWhitelist() {
        List<PromptContractValidator.HeaderItem> headers = List.of(
                new PromptContractValidator.HeaderItem(2, "需求岗位"),
                new PromptContractValidator.HeaderItem(5, "职位简述"),
                new PromptContractValidator.HeaderItem(6, "")
        );
        Map<String, String> dbFields = Map.of(
                "original_job_name", "岗位名称",
                "job_description", "职位描述",
                "published_date", "发布日期"
        );
        List<String> reserved = List.of("published_date");

        String validJson = """
                [
                  {"sourceIndex":2,"sourceHeader":"需求岗位","targetField":"original_job_name","targetFieldName":"岗位名称","matchType":"AI 语义匹配","reason":"指岗位名称"},
                  {"sourceIndex":5,"sourceHeader":"职位简述","targetField":null,"targetFieldName":null,"matchType":"待确认","reason":"不能替代完整描述"},
                  {"sourceIndex":6,"sourceHeader":"","targetField":null,"targetFieldName":null,"matchType":"待确认","reason":"表头为空"}
                ]
                """;
        var mapped = validator.validateFieldMapping(validJson, headers, dbFields, reserved);
        assertThat(mapped).hasSize(3);
        assertThat(mapped.get(0).targetField()).isEqualTo("original_job_name");
        assertThat(mapped.get(1).matchType()).isEqualTo("待确认");

        // Reserved field collision or unknown target field or modified header -> 502 (T03-03)
        String invalidReserved = """
                [
                  {"sourceIndex":2,"sourceHeader":"需求岗位","targetField":"published_date","targetFieldName":"发布日期","matchType":"AI 语义匹配","reason":"抢占"},
                  {"sourceIndex":5,"sourceHeader":"职位简述","targetField":null,"targetFieldName":null,"matchType":"待确认","reason":"x"},
                  {"sourceIndex":6,"sourceHeader":"","targetField":null,"targetFieldName":null,"matchType":"待确认","reason":"y"}
                ]
                """;
        assertThatThrownBy(() -> validator.validateFieldMapping(invalidReserved, headers, dbFields, reserved))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void t05ShouldValidateFactIdsWhitelistDuplicatesAndEmptyArray() {
        List<PromptContractValidator.ReportFactItem> facts = List.of(
                new PromptContractValidator.ReportFactItem("F1", "样本包含 2800 条长三角岗位记录。"),
                new PromptContractValidator.ReportFactItem("F2", "Java 开发工程师需求居首。")
        );

        assertThat(validator.validateReportSummary("{\"factIds\":[\"F1\",\"F2\"]}", facts))
                .containsExactly("F1", "F2");
        assertThat(validator.validateReportSummary("{\"factIds\":[]}", facts)).isEmpty();

        // Out-of-whitelist or duplicate -> 502 (T05-02)
        assertThatThrownBy(() -> validator.validateReportSummary("{\"factIds\":[\"F99\"]}", facts))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThatThrownBy(() -> validator.validateReportSummary("{\"factIds\":[\"F1\",\"F1\"]}", facts))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }
}
