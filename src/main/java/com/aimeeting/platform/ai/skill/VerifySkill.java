package com.aimeeting.platform.ai.skill;

import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.service.LlmAnalysisService;
import com.aimeeting.platform.modules.transcript.entity.Transcript;
import com.aimeeting.platform.modules.transcript.entity.TranscriptSegment;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class VerifySkill {

    private static final int MAX_SEGMENTS_IN_PROMPT = 40;
    private static final Pattern OWNER_PATTERN = Pattern.compile("^[\\p{L}\\p{N}\\s_\\-]{1,64}$");

    private final LlmAnalysisService llmAnalysisService;
    private final ObjectMapper objectMapper;

    public VerifySkill(LlmAnalysisService llmAnalysisService, ObjectMapper objectMapper) {
        this.llmAnalysisService = llmAnalysisService;
        this.objectMapper = objectMapper;
    }

    public VerifyResult verify(
            JsonNode candidate,
            Transcript transcript,
            List<TranscriptSegment> segments,
            String schemaVersion
    ) {
        List<String> failedFields = new ArrayList<>();
        List<String> issues = new ArrayList<>();

        validateRequiredText(candidate, "summary", failedFields, issues);
        validateRequiredText(candidate, "customer_needs", failedFields, issues);
        validateRequiredText(candidate, "suggestions", failedFields, issues);
        validateIntention(candidate, failedFields, issues);
        validateActionItems(candidate.path("action_items"), failedFields, issues);
        validateRiskTags(candidate.path("risk_tags"), failedFields, issues);

        EvidenceCheckResult evidenceCheck = checkEvidenceSupport(candidate, transcript, segments, schemaVersion);
        for (String unsupportedField : evidenceCheck.unsupportedFields()) {
            failedFields.add(unsupportedField);
            issues.add("Unsupported by transcript evidence: " + unsupportedField);
        }
        issues.addAll(evidenceCheck.issues());

        Set<String> distinctFailed = new LinkedHashSet<>(failedFields);
        Set<String> distinctIssues = new LinkedHashSet<>(issues);
        return new VerifyResult(
                distinctFailed.isEmpty(),
                new ArrayList<>(distinctFailed),
                new ArrayList<>(distinctIssues),
                evidenceCheck.structuredJson(),
                evidenceCheck.rawOutput()
        );
    }

    private void validateRequiredText(JsonNode candidate, String field, List<String> failedFields, List<String> issues) {
        String value = candidate.path(field).asText(null);
        if (!StringUtils.hasText(value)) {
            failedFields.add(field);
            issues.add("Missing required field: " + field);
        }
    }

    private void validateIntention(JsonNode candidate, List<String> failedFields, List<String> issues) {
        String intention = candidate.path("intention_level").asText(null);
        if (!StringUtils.hasText(intention)) {
            failedFields.add("intention_level");
            issues.add("Missing required field: intention_level");
            return;
        }
        String normalized = intention.trim().toUpperCase(Locale.ROOT);
        if (!"HIGH".equals(normalized) && !"MEDIUM".equals(normalized) && !"LOW".equals(normalized)) {
            failedFields.add("intention_level");
            issues.add("Invalid intention_level: " + intention);
        }
    }

    private void validateActionItems(JsonNode actionItemsNode, List<String> failedFields, List<String> issues) {
        if (actionItemsNode == null || !actionItemsNode.isArray()) {
            failedFields.add("action_items");
            issues.add("action_items must be an array");
            return;
        }
        for (int i = 0; i < actionItemsNode.size(); i++) {
            JsonNode item = actionItemsNode.get(i);
            String content = item.path("content").asText(null);
            if (!StringUtils.hasText(content)) {
                failedFields.add("action_items");
                issues.add("action_items[" + i + "].content is required");
            }

            String owner = item.path("owner").asText(null);
            if (!StringUtils.hasText(owner)) {
                failedFields.add("action_items");
                issues.add("action_items[" + i + "].owner is required");
            } else if (!isValidOwner(owner)) {
                failedFields.add("action_items");
                issues.add("action_items[" + i + "].owner is invalid: " + owner);
            }

            String deadline = item.path("deadline").asText(null);
            if (StringUtils.hasText(deadline) && !isValidDeadline(deadline)) {
                failedFields.add("action_items");
                issues.add("action_items[" + i + "].deadline must be YYYY-MM-DD");
            }
        }
    }

    private boolean isValidOwner(String owner) {
        String normalized = owner.trim();
        if (!OWNER_PATTERN.matcher(normalized).matches()) {
            return false;
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        return !"unknown".equals(lower)
                && !"tbd".equals(lower)
                && !"none".equals(lower)
                && !"待定".equals(normalized)
                && !"未知".equals(normalized);
    }

    private boolean isValidDeadline(String deadline) {
        try {
            LocalDate.parse(deadline.trim());
            return true;
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    private void validateRiskTags(JsonNode riskTagsNode, List<String> failedFields, List<String> issues) {
        if (riskTagsNode == null || !riskTagsNode.isArray()) {
            failedFields.add("risk_tags");
            issues.add("risk_tags must be an array");
        }
    }

    private EvidenceCheckResult checkEvidenceSupport(
            JsonNode candidate,
            Transcript transcript,
            List<TranscriptSegment> segments,
            String schemaVersion
    ) {
        String systemPrompt = """
                You are VerifySkill for sales meeting analysis.
                Validate whether analysis conclusions are supported by transcript evidence.
                Return valid JSON only:
                {
                  "unsupported_fields":["summary","customer_needs","action_items","intention_level","risk_tags","suggestions"],
                  "issues":["string"]
                }
                Rules:
                1) unsupported_fields may only use the top-level fields listed above.
                2) If a field is mostly supported, do not mark it unsupported.
                3) No markdown.
                """;

        String userPrompt = """
                Candidate analysis JSON:
                """ + safeJson(candidate) + "\n\nTranscript segments:\n" + renderSegments(segments);

        LlmResult result = llmAnalysisService.analyze(
                new LlmRequest(
                        systemPrompt,
                        userPrompt,
                        transcript == null ? null : transcript.getFullText(),
                        schemaVersion
                )
        );
        JsonNode root = result.structuredJson();
        List<String> unsupportedFields = normalizeUnsupportedFields(root.path("unsupported_fields"));
        List<String> issues = parseStringArray(root.path("issues"));
        return new EvidenceCheckResult(unsupportedFields, issues, root, result.rawOutput());
    }

    private List<String> normalizeUnsupportedFields(JsonNode unsupportedFieldsNode) {
        if (unsupportedFieldsNode == null || !unsupportedFieldsNode.isArray()) {
            return List.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (JsonNode item : unsupportedFieldsNode) {
            String raw = item == null ? null : item.asText(null);
            String topLevel = normalizeField(raw);
            if (topLevel != null) {
                normalized.add(topLevel);
            }
        }
        return new ArrayList<>(normalized);
    }

    private String normalizeField(String rawField) {
        if (!StringUtils.hasText(rawField)) {
            return null;
        }
        String normalized = rawField.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("action_items")) {
            return "action_items";
        }
        if (normalized.startsWith("risk_tags")) {
            return "risk_tags";
        }
        if (normalized.startsWith("summary")) {
            return "summary";
        }
        if (normalized.startsWith("customer_needs")) {
            return "customer_needs";
        }
        if (normalized.startsWith("intention_level")) {
            return "intention_level";
        }
        if (normalized.startsWith("suggestions")) {
            return "suggestions";
        }
        return null;
    }

    private List<String> parseStringArray(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : arrayNode) {
            String value = item == null ? null : item.asText(null);
            if (StringUtils.hasText(value)) {
                values.add(value.trim());
            }
        }
        return values;
    }

    private String renderSegments(List<TranscriptSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return "(none)";
        }
        int limit = Math.min(segments.size(), MAX_SEGMENTS_IN_PROMPT);
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < limit; i++) {
            TranscriptSegment segment = segments.get(i);
            String text = segment.getText() == null ? "" : segment.getText().replace('\n', ' ').trim();
            if (text.length() > 200) {
                text = text.substring(0, 200);
            }
            builder.append("- [")
                    .append(segment.getSegmentIndex())
                    .append("] ")
                    .append(segment.getStartTimeMs())
                    .append("-")
                    .append(segment.getEndTimeMs())
                    .append("ms: ")
                    .append(text)
                    .append("\n");
        }
        return builder.toString();
    }

    private String safeJson(JsonNode node) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    public record VerifyResult(
            boolean passed,
            List<String> failedFields,
            List<String> issues,
            JsonNode structuredJson,
            String rawOutput
    ) {
    }

    private record EvidenceCheckResult(
            List<String> unsupportedFields,
            List<String> issues,
            JsonNode structuredJson,
            String rawOutput
    ) {
    }
}
