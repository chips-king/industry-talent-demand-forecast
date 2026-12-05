package io.github.chipsking.talentforecast.data.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 招聘字段清洗与结构化解析器（HTML 标签剥离、Excel 日期序列、薪资/学历/经验映射、SHA-256 去重键）。
 */
public final class RecruitmentFieldParser {

    private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 30);
    private static final Pattern BLOCK_OR_BR_TAG = Pattern.compile("(?is)<\\s*/?\\s*(?:br|p|div|li|tr|h[1-6])\\b[^>]*>");
    private static final Pattern ANY_HTML_TAG = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern TRAILING_TRUNCATED_TAG = Pattern.compile("(?is)<\\s*/?\\s*(?:br|p|div|span|li|tr|td|th|ul|ol|h[1-6]|strong|em|font|a)(?:\\s[^>]*)?$");
    private static final Pattern MULTI_WS = Pattern.compile("\\s+");
    private static final Pattern EXCEL_NUMBER = Pattern.compile("^\\d+(?:\\.\\d+)?$");
    private static final Pattern RANGE_NUMBER = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[-~至到]\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern SINGLE_NUMBER = Pattern.compile("(\\d+(?:\\.\\d+)?)");

    private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm"),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm")
    );
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("yyyy/M/d"),
            DateTimeFormatter.ofPattern("yyyy-M-d"),
            DateTimeFormatter.ofPattern("yyyy.M.d"),
            DateTimeFormatter.ofPattern("yyyy年M月d日"),
            DateTimeFormatter.ofPattern("M/d/yyyy"),
            DateTimeFormatter.ofPattern("M/d/yy")
    );

    private static final List<String> IT_KEYWORDS = List.of(
            "it服务", "it_service", "软件", "信息服务", "信息技术", "计算机", "互联网", "人工智能", "大数据", "云计算", "电子信息", "软件开发"
    );

    private RecruitmentFieldParser() {
    }

    public static String cleanJobDescription(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = BLOCK_OR_BR_TAG.matcher(raw).replaceAll(" ");
        text = ANY_HTML_TAG.matcher(text).replaceAll(" ");
        text = TRAILING_TRUNCATED_TAG.matcher(text).replaceAll(" ");
        text = text.replace("&nbsp;", " ")
                .replace("&#160;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("\u00A0", " ");
        text = MULTI_WS.matcher(text).replaceAll(" ").trim();
        return text.isEmpty() ? null : text;
    }

    public static ParsedPublication parsePublicationDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ParsedPublication(null, null);
        }
        String s = raw.trim();
        if (EXCEL_NUMBER.matcher(s).matches()) {
            try {
                double serial = Double.parseDouble(s);
                if (serial >= 20000 && serial <= 80000) {
                    long wholeDays = (long) Math.floor(serial);
                    LocalDate date = EXCEL_EPOCH.plusDays(wholeDays);
                    double frac = serial - wholeDays;
                    LocalDateTime dateTime = null;
                    if (frac > 0.0001) {
                        long sec = Math.min(86399L, Math.round(frac * 86400.0));
                        dateTime = LocalDateTime.of(date, LocalTime.ofSecondOfDay(sec));
                    }
                    return new ParsedPublication(date, dateTime);
                }
            } catch (NumberFormatException ignored) {
                // fall through to string date parsers
            }
        }

        try {
            OffsetDateTime odt = OffsetDateTime.parse(s);
            return new ParsedPublication(odt.toLocalDate(), odt.toLocalDateTime());
        } catch (Exception ignored) {
        }

        for (DateTimeFormatter fmt : DATE_TIME_FORMATS) {
            try {
                LocalDateTime ldt = LocalDateTime.parse(s, fmt);
                return new ParsedPublication(ldt.toLocalDate(), ldt);
            } catch (Exception ignored) {
            }
        }

        for (DateTimeFormatter fmt : DATE_FORMATS) {
            try {
                LocalDate ld = LocalDate.parse(s, fmt);
                return new ParsedPublication(ld, null);
            } catch (Exception ignored) {
            }
        }
        return new ParsedPublication(null, null);
    }

    public static SalaryRange parseSalary(Integer rawMin, Integer rawMax, String salaryText) {
        if (rawMin != null || rawMax != null) {
            Integer min = (rawMin != null && rawMin > 0) ? rawMin : null;
            Integer max = (rawMax != null && rawMax > 0) ? rawMax : null;
            if (min != null && max != null && min > max) {
                return new SalaryRange(max, min);
            }
            return new SalaryRange(min, max);
        }
        if (salaryText == null || salaryText.isBlank()) {
            return new SalaryRange(null, null);
        }
        String s = salaryText.trim().toLowerCase(Locale.ROOT);
        if (s.contains("面议") || s.contains("保密")) {
            return new SalaryRange(null, null);
        }
        int multiplier = 1;
        if (s.contains("万")) {
            multiplier = 10000;
        } else if (s.contains("k") || s.contains("千")) {
            multiplier = 1000;
        }
        Matcher rangeMatcher = RANGE_NUMBER.matcher(s);
        if (rangeMatcher.find()) {
            double v1 = Double.parseDouble(rangeMatcher.group(1));
            double v2 = Double.parseDouble(rangeMatcher.group(2));
            int min = (int) Math.round(v1 * multiplier);
            int max = (int) Math.round(v2 * multiplier);
            return min <= max ? new SalaryRange(min, max) : new SalaryRange(max, min);
        }
        Matcher singleMatcher = SINGLE_NUMBER.matcher(s);
        if (singleMatcher.find()) {
            int v = (int) Math.round(Double.parseDouble(singleMatcher.group(1)) * multiplier);
            return new SalaryRange(v, v);
        }
        return new SalaryRange(null, null);
    }

    public static String mapEducationCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.contains("博士")) {
            return "DOCTOR";
        }
        if (s.contains("EMBA") || s.contains("MBA")) {
            return "EMBA";
        }
        if (s.contains("硕士") || s.contains("研究生")) {
            return "MASTER";
        }
        if (s.contains("本科")) {
            return "BACHELOR";
        }
        if (s.contains("大专") || s.contains("专科") || s.contains("高职")) {
            return "JUNIOR_COLLEGE";
        }
        if (s.contains("中专") || s.contains("中技") || s.contains("职高") || s.contains("技校")) {
            return "VOCATIONAL";
        }
        if (s.contains("高中")) {
            return "HIGH_SCHOOL";
        }
        if (s.contains("初中")) {
            return "BELOW_HIGH_SCHOOL";
        }
        if (s.contains("不限")) {
            return "UNLIMITED";
        }
        return null;
    }

    public static String mapExperienceCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        if (s.contains("不限")) {
            return "UNLIMITED";
        }
        if (s.contains("应届") || s.contains("无经验") || s.contains("在校")) {
            return "NO_EXP";
        }
        if (s.contains("1年以下") || s.contains("1年以内") || s.contains("一年以下")) {
            return "LT_1_YEAR";
        }
        if (s.contains("1-3年") || s.contains("1～3年")) {
            return "1_3_YEARS";
        }
        if (s.contains("3-5年") || s.contains("3～5年")) {
            return "3_5_YEARS";
        }
        if (s.contains("5-10年") || s.contains("5～10年")) {
            return "5_10_YEARS";
        }
        if (s.contains("10年以上")) {
            return "GT_10_YEARS";
        }
        return null;
    }

    public static List<String> extractCandidateCityNames(String rawLocation) {
        if (rawLocation == null || rawLocation.isBlank()) {
            return List.of();
        }
        String[] parts = rawLocation.trim().split("[-/,，、;；\\s]+");
        Set<String> candidates = new LinkedHashSet<>();
        for (String p : parts) {
            String trimmed = p.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            candidates.add(trimmed);
            if (trimmed.endsWith("市") && trimmed.length() > 1) {
                candidates.add(trimmed.substring(0, trimmed.length() - 1));
            }
        }
        return new ArrayList<>(candidates);
    }

    public static boolean isItServiceIndustry(String industryRaw) {
        if (industryRaw == null || industryRaw.isBlank()) {
            return true;
        }
        String lower = industryRaw.trim().toLowerCase(Locale.ROOT);
        return IT_KEYWORDS.stream().anyMatch(lower::contains);
    }

    public static byte[] sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record ParsedPublication(LocalDate publishedDate, LocalDateTime publishedAt) {
    }

    public record SalaryRange(Integer min, Integer max) {
    }
}
