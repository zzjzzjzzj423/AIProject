package com.aimeeting.platform.ai.skill;

import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.service.LlmAnalysisService;
import com.aimeeting.platform.modules.transcript.entity.Transcript;
import com.aimeeting.platform.modules.transcript.entity.TranscriptSegment;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

@Component
public class RepairSkill {

    private static final int MAX_SEGMENTS_IN_PROMPT = 40;

    private final LlmAnalysisService llmAnalysisService;
    private final ObjectMapper objectMapper;

    public RepairSkill(LlmAnalysisService llmAnalysisService, ObjectMapper objectMapper) {
        this.llmAnalysisService = llmAnalysisService;
        this.objectMapper = objectMapper;
    }

    public RepairResult repair(
            JsonNode candidate,
            VerifySkill.VerifyResult verifyResult,
            PlannerSkill.PlannerOutput plan,
            Transcript transcript,
            List<TranscriptSegment> segments,
            String schemaVersion
    ) {
        if (verifyResult == null || verifyResult.failedFields() == null || verifyResult.failedFields().isEmpty()) {
            return new RepairResult(objectMapper.createObjectNode(), "{}", objectMapper.createObjectNode());
        }

        String systemPrompt = """
                You are RepairSkill for sales meeting analysis.
                Repair only the failed fields and keep all other fields unchanged.
                Return valid JSON only:
                {
                  "patched_fields": {
                    "summary": "...",
                    "customer_needs": "...",
                    "action_items": [{"content":"...","owner":"...","deadline":"YYYY-MM-DD"}],
                    "intention_level": "HIGH|MEDIUM|LOW",
                    "risk_tags": ["..."],
                    "suggestions": "..."
                  }
                }
                Rules:
                1) patched_fields may only contain failed fields.
                2) Do not output fields that are not in failed_fields.
                3) Use transcript evidence only. Do not fabricate.
                4) No markdown.
                """;

        String userPrompt = """
                failed_fields:
                """ + verifyResult.failedFields() + "\n\nvalidation_issues:\n" + verifyResult.issues()
                + "\n\nplanner_topics:\n" + summarizeTopics(plan)
                + "\n\nplanner_open_questions:\n" + (plan == null ? List.of() : plan.openQuestions())
                + "\n\ncandidate_analysis_json:\n" + safeJson(candidate)
                + "\n\ntranscript_segments:\n" + renderSegments(segments);

        LlmResult result = llmAnalysisService.analyze(
                new LlmRequest(
                        systemPrompt,
                        userPrompt,
                        transcript == null ? null : transcript.getFullText(),
                        schemaVersion
                )
        );

        JsonNode root = result.structuredJson();
        JsonNode patchedFields = root.path("patched_fields");
        if (!patchedFields.isObject()) {
            patchedFields = objectMapper.createObjectNode();
        }
        return new RepairResult((ObjectNode) patchedFields, result.rawOutput(), root);
    }

    private String summarizeTopics(PlannerSkill.PlannerOutput plan) {
        if (plan == null || plan.topics() == null || plan.topics().isEmpty()) {
            return "[]";
        }
        List<String> topicTexts = new ArrayList<>();
        for (PlannerSkill.PlanTopic topic : plan.topics()) {
            if (topic == null || !StringUtils.hasText(topic.topic())) {
                continue;
            }
            topicTexts.add(topic.topic() + " -> " + topic.evidenceSegmentIndexes());
        }
        return topicTexts.toString();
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

    public record RepairResult(
            ObjectNode patchedFields,
            String rawOutput,
            JsonNode structuredJson
    ) {
    }
}
