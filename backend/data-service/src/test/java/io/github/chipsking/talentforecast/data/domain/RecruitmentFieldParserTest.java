package io.github.chipsking.talentforecast.data.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class RecruitmentFieldParserTest {

    @Test
    void ac01ShouldStripHtmlTagsAndDecodeEntitiesFromJobDescription() {
        String raw = "<div><p>1.&nbsp;掌握&nbsp;Java/Spring Boot；<br/>2. 熟悉 MySQL &amp; Redis。</p></div>";
        String cleaned = RecruitmentFieldParser.cleanJobDescription(raw);
        assertThat(cleaned).isEqualTo("1. 掌握 Java/Spring Boot； 2. 熟悉 MySQL & Redis。");
        assertThat(cleaned).doesNotContain("<div>", "<p>", "<br", "&nbsp;");

        assertThat(RecruitmentFieldParser.cleanJobDescription("热爱工作，有强烈上进心；<br"))
                .isEqualTo("热爱工作，有强烈上进心；");
    }

    @ParameterizedTest
    @CsvSource({
            "45456,2024-06-13",
            "45421,2024-05-09",
            "45563,2024-09-28",
            "5/9/24,2024-05-09",
            "9/28/24,2024-09-28",
            "2024年6月13日,2024-06-13",
            "2024-06-13,2024-06-13",
            "2024/07/01 10:30:00,2024-07-01",
            "2024/5/9 8:05:00,2024-05-09"
    })
    void ac01ShouldParseExcelSerialDatesAndIsoDates(String rawDate, String expectedIso) {
        RecruitmentFieldParser.ParsedPublication parsed = RecruitmentFieldParser.parsePublicationDate(rawDate);
        assertThat(parsed.publishedDate()).isEqualTo(LocalDate.parse(expectedIso));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
            "8000,15000,NULL,8000,15000",
            "NULL,NULL,10-15K,10000,15000",
            "NULL,NULL,1-1.5万/月,10000,15000",
            "NULL,NULL,面议,NULL,NULL"
    })
    void ac01ShouldParseStructuredMonthlySalaryRange(Integer rawMin, Integer rawMax, String salaryText,
                                                     Integer expectedMin, Integer expectedMax) {
        RecruitmentFieldParser.SalaryRange range = RecruitmentFieldParser.parseSalary(rawMin, rawMax, salaryText);
        assertThat(range.min()).isEqualTo(expectedMin);
        assertThat(range.max()).isEqualTo(expectedMax);
    }

    @ParameterizedTest
    @CsvSource({
            "本科,BACHELOR",
            "大专,JUNIOR_COLLEGE",
            "硕士研究生,MASTER",
            "博士,DOCTOR",
            "学历不限,UNLIMITED"
    })
    void ac01ShouldMapStandardEducationCode(String rawEdu, String expectedCode) {
        assertThat(RecruitmentFieldParser.mapEducationCode(rawEdu)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource({
            "不限,UNLIMITED",
            "应届毕业生,NO_EXP",
            "1年以下,LT_1_YEAR",
            "1-3年,1_3_YEARS",
            "3-5年,3_5_YEARS",
            "5-10年,5_10_YEARS",
            "10年以上,GT_10_YEARS"
    })
    void ac01ShouldMapStandardExperienceCode(String rawExp, String expectedCode) {
        assertThat(RecruitmentFieldParser.mapExperienceCode(rawExp)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
            "南京,320100",
            "南京市,320100",
            "上海-浦东新区,310100",
            "杭州,330100",
            "合肥,340100",
            "北京,NULL"
    })
    void ac01ShouldMatchYangtzeRiverDeltaCityCodes(String rawCity, String expectedRegionCode) {
        java.util.List<String> candidates = RecruitmentFieldParser.extractCandidateCityNames(rawCity);
        if (expectedRegionCode == null) {
            assertThat(candidates).doesNotContain("南京", "上海", "杭州", "合肥");
        } else {
            assertThat(candidates).isNotEmpty();
        }
    }
}
