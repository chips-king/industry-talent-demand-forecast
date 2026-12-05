package io.github.chipsking.talentforecast.ai.domain;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Implements: REQ-01, REQ-04, REQ-10, AC-04, AC-10
@Component
public class PromptContractValidator {

    private static final Set<String> VALID_SKILL_CATEGORIES = Set.of("专业技能", "开发工具", "工程能力");
    private static final Set<String> VALID_EVIDENCE_FIELDS = Set.of("originalJobName", "jobDescription");
    private static final List<String> TITLE_REQUIREMENT_MARKERS = List.of(
            "须", "需", "要求", "掌握", "熟练", "熟悉", "精通", "具备", "懂", "会"
    );

    private final ObjectMapper strictMapper;

    public PromptContractValidator(ObjectMapper baseMapper) {
        this.strictMapper = baseMapper.copy()
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }

    public List<ExtractedSkillItem> validateSkillExtraction(String rawContent,
                                                            String originalJobName,
                                                            String jobDescription) {
        JsonNode root = parseStrictJson(rawContent, "T-01");
        if (!root.isObject() || root.size() != 1 || !root.has("skills") || !root.get("skills").isArray()) {
            throw badOutput("T-01 模型输出不符合根节点仅含 skills 数组的 Schema 契约");
        }

        List<ExtractedSkillItem> items = new ArrayList<>();
        for (JsonNode item : root.get("skills")) {
            if (!item.isObject() || item.size() != 4) {
                throw badOutput("T-01 模型输出技能条目字段数量或结构不合法");
            }
            String skillName = requireText(item, "skillName", 255);
            String category = requireText(item, "category", 64);
            String evidenceField = requireText(item, "evidenceField", 64);
            String evidence = requireText(item, "evidence", 4000);

            if (!VALID_SKILL_CATEGORIES.contains(category)) {
                throw badOutput("T-01 模型输出非法技能类别: " + category);
            }
            if (!VALID_EVIDENCE_FIELDS.contains(evidenceField)) {
                throw badOutput("T-01 模型输出非法引文字段: " + evidenceField);
            }

            String targetSourceText = "originalJobName".equals(evidenceField) ? originalJobName : jobDescription;
            if (targetSourceText == null || !targetSourceText.contains(evidence)) {
                throw badOutput("T-01 引文未能与输入字段逐字匹配: " + evidence);
            }
            if (!evidence.contains(skillName)) {
                throw badOutput("T-01 skillName 必须为引文连续子串: " + skillName);
            }
            if ("originalJobName".equals(evidenceField) && !hasRequirementContext(targetSourceText)) {
                throw badOutput("T-01 仅岗位标题未含明确要求语境时不可作为独立技能证据");
            }
            items.add(new ExtractedSkillItem(skillName, category, evidenceField, evidence));
        }
        return items;
    }

    public TagMappingResult validateSkillTagMapping(String rawContent, List<TagCandidate> candidates) {
        JsonNode root = parseStrictJson(rawContent, "T-02");
        if (!root.isObject() || root.size() != 2 || !root.has("suggestedSkillId") || !root.has("reason")) {
            throw badOutput("T-02 模型输出不符合 suggestedSkillId/reason Schema 契约");
        }
        String reason = requireText(root, "reason", 2000);
        JsonNode idNode = root.get("suggestedSkillId");
        String suggestedId;
        if (idNode.isNull()) {
            suggestedId = null;
        } else if (idNode.isTextual() && !idNode.asText().isBlank()) {
            suggestedId = idNode.asText();
            boolean inCandidates = candidates.stream().anyMatch(c -> c.skillId().equals(suggestedId));
            if (!inCandidates) {
                throw badOutput("T-02 推荐标签 ID 不在本次候选集合内: " + suggestedId);
            }
        } else {
            throw badOutput("T-02 suggestedSkillId 必须为字符串或 null");
        }
        return new TagMappingResult(suggestedId, reason);
    }

    public List<FieldMappingItem> validateFieldMapping(String rawContent,
                                                       List<HeaderItem> headers,
                                                       Map<String, String> databaseFields,
                                                       List<String> reservedFields) {
        JsonNode root = parseStrictJson(rawContent, "T-03");
        if (!root.isArray() || root.size() != headers.size()) {
            throw badOutput("T-03 模型输出列数与输入表头不一致");
        }
        Set<String> reservedSet = reservedFields == null ? Set.of() : new HashSet<>(reservedFields);
        Set<String> claimedTargets = new HashSet<>();
        List<FieldMappingItem> result = new ArrayList<>();

        for (int i = 0; i < headers.size(); i++) {
            HeaderItem expected = headers.get(i);
            JsonNode item = root.get(i);
            if (!item.isObject() || item.size() != 6
                    || !item.has("sourceIndex") || !item.has("sourceHeader")
                    || !item.has("targetField") || !item.has("targetFieldName")
                    || !item.has("matchType") || !item.has("reason")) {
                throw badOutput("T-03 模型输出字段条目缺少必填键或包含额外键");
            }
            if (!item.get("sourceIndex").isIntegralNumber()
                    || item.get("sourceIndex").asInt() != expected.sourceIndex()) {
                throw badOutput("T-03 sourceIndex 未按原顺序保留");
            }
            if (!item.get("sourceHeader").isTextual()
                    || !item.get("sourceHeader").asText().equals(expected.sourceHeader())) {
                throw badOutput("T-03 sourceHeader 未逐字保留");
            }
            String matchType = requireText(item, "matchType", 32);
            String reason = requireText(item, "reason", 2000);
            JsonNode tfNode = item.get("targetField");
            JsonNode tfnNode = item.get("targetFieldName");

            if ("待确认".equals(matchType)) {
                if (!tfNode.isNull() || !tfnNode.isNull()) {
                    throw badOutput("T-03 待确认项的 targetField 与 targetFieldName 必须为 null");
                }
                result.add(new FieldMappingItem(expected.sourceIndex(), expected.sourceHeader(), null, null, matchType, reason));
            } else if ("AI 语义匹配".equals(matchType)) {
                String targetField = requireText(item, "targetField", 128);
                String targetFieldName = requireText(item, "targetFieldName", 128);
                String expectedName = databaseFields.get(targetField);
                if (expectedName == null || !expectedName.equals(targetFieldName)) {
                    throw badOutput("T-03 推荐字段不在白名单或键值名称不一致: " + targetField);
                }
                if (reservedSet.contains(targetField) || !claimedTargets.add(targetField)) {
                    throw badOutput("T-03 目标字段已被占用或存在多列冲突: " + targetField);
                }
                result.add(new FieldMappingItem(expected.sourceIndex(), expected.sourceHeader(),
                        targetField, targetFieldName, matchType, reason));
            } else {
                throw badOutput("T-03 matchType 非法: " + matchType);
            }
        }
        return result;
    }

    public JsonNode parseStrictJson(String rawContent, String templateCode) {
        if (rawContent == null || rawContent.isBlank()) {
            throw badOutput(templateCode + " 模型返回空输出");
        }
        String trimmed = stripOptionalCodeFence(rawContent.trim());
        try {
            return strictMapper.readTree(trimmed);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MODEL_OUTPUT_INVALID",
                    templateCode + " 模型输出 JSON 解析失败或包含重复键", ex);
        }
    }

    private static String stripOptionalCodeFence(String s) {
        if (s.startsWith("```") && s.endsWith("```")) {
            int firstNewline = s.indexOf('\n');
            if (firstNewline > 0 && s.length() - 3 > firstNewline + 1) {
                return s.substring(firstNewline + 1, s.length() - 3).trim();
            }
        }
        return s;
    }

    private static String requireText(JsonNode node, String field, int maxLen) {
        JsonNode v = node.get(field);
        if (v == null || !v.isTextual()) {
            throw badOutput("模型输出字段类型错误或缺失: " + field);
        }
        String text = v.asText();
        if (text.isBlank() || text.length() > maxLen) {
            throw badOutput("模型输出字段为空或超长: " + field);
        }
        return text;
    }

    private static boolean hasRequirementContext(String title) {
        for (String marker : TITLE_REQUIREMENT_MARKERS) {
            if (title.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    public List<String> validateReportSummary(String rawContent, List<ReportFactItem> facts) {
        JsonNode root = parseStrictJson(rawContent, "T-05");
        if (!root.isObject() || root.size() != 1 || !root.has("factIds") || !root.get("factIds").isArray()) {
            throw badOutput("T-05 模型输出不符合根节点仅含 factIds 数组的 Schema 契约");
        }
        Set<String> allowedIds = new HashSet<>();
        if (facts != null) {
            facts.forEach(f -> allowedIds.add(f.factId()));
        }
        Set<String> seen = new HashSet<>();
        List<String> selected = new ArrayList<>();
        for (JsonNode idNode : root.get("factIds")) {
            if (!idNode.isTextual() || idNode.asText().isBlank()) {
                throw badOutput("T-05 factIds 元素必须为非空字符串");
            }
            String fid = idNode.asText();
            if (!allowedIds.contains(fid)) {
                throw badOutput("T-05 选中的 factId 不在本次核验事实白名单内: " + fid);
            }
            if (!seen.add(fid)) {
                throw badOutput("T-05 存在重复选中的 factId: " + fid);
            }
            selected.add(fid);
        }
        return selected;
    }

    private static ApiException badOutput(String message) {
        return new ApiException(HttpStatus.BAD_GATEWAY, "MODEL_OUTPUT_INVALID", message);
    }

    public record ExtractedSkillItem(String skillName, String category, String evidenceField, String evidence) {}
    public record TagCandidate(String skillId, String skillName, String category) {}
    public record TagMappingResult(String suggestedSkillId, String reason) {}
    public record HeaderItem(int sourceIndex, String sourceHeader) {}
    public record FieldMappingItem(int sourceIndex, String sourceHeader, String targetField,
                                   String targetFieldName, String matchType, String reason) {}
    public record ReportFactItem(String factId, String statement) {}
}
