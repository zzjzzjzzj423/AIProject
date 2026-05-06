package com.aimeeting.platform.ai.skill;

import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.service.LlmAnalysisService;
import com.aimeeting.platform.modules.transcript.entity.TranscriptSegment;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Component
public class PlannerSkill {

    private static final int MAX_SEGMENTS_IN_PROMPT = 40;

    private final LlmAnalysisService llmAnalysisService;

    public PlannerSkill(LlmAnalysisService llmAnalysisService) {
        this.llmAnalysisService = llmAnalysisService;
    }

    public PlannerOutput plan(
            String transcriptText,
            List<TranscriptSegment> transcriptSegments,
            String schemaVersion
    ) {
        String systemPrompt = """
                You are PlannerSkill for sales meeting analysis.
                First make an extraction plan, do not output final analysis fields.
                Return valid JSON only with this schema:
                {
                  "topics":[
                    {
                      "topic":"string",
                      "evidence_segment_indexes":[0,1],
                      "pending_questions":["string"]
                    }
                  ],
                  "evidence_focus_segment_indexes":[0,1],
                  "open_questions":["string"]
                }
                Rules:
                1) Keep topic names concise.
                2) evidence_segment_indexes must reference transcript segment_index values.
                3) open_questions should only include truly missing information.
                4) No markdown.
                """;

        String userPrompt = """
                Build a plan before extraction.
                Segments:
                """ + renderSegments(transcriptSegments) + "\n\nUse transcript text for context.";

        LlmResult result = llmAnalysisService.analyze(
                new LlmRequest(
                        systemPrompt,
                        userPrompt,
                        transcriptText,
                        schemaVersion
                )
        );
        JsonNode root = result.structuredJson();
        List<PlanTopic> topics = parseTopics(root.path("topics"));
        List<Integer> evidenceIndexes = parseEvidenceIndexes(root.path("evidence_focus_segment_indexes"));
        if (evidenceIndexes.isEmpty()) {
            evidenceIndexes = defaultEvidenceIndexes(transcriptSegments);
        }
        List<String> openQuestions = parseStringArray(root.path("open_questions"));

        return new PlannerOutput(topics, evidenceIndexes, openQuestions, result.rawOutput(), root);
    }

    private String renderSegments(List<TranscriptSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return "(none)";
        }
        StringBuilder builder = new StringBuilder();
        int limit = Math.min(segments.size(), MAX_SEGMENTS_IN_PROMPT);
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

    private List<PlanTopic> parseTopics(JsonNode topicsNode) {
        if (topicsNode == null || !topicsNode.isArray()) {
            return List.of();
        }
        List<PlanTopic> topics = new ArrayList<>();
        for (JsonNode topicNode : topicsNode) {
            String topic = topicNode.path("topic").asText(null);
            if (!StringUtils.hasText(topic)) {
                continue;
            }
            topics.add(new PlanTopic(
                    topic.trim(),
                    parseEvidenceIndexes(topicNode.path("evidence_segment_indexes")),
                    parseStringArray(topicNode.path("pending_questions"))
            ));
        }
        return topics;
    }

    private List<Integer> parseEvidenceIndexes(JsonNode indexesNode) {
        if (indexesNode == null || !indexesNode.isArray()) {
            return List.of();
        }
        Set<Integer> values = new LinkedHashSet<>();
        for (JsonNode item : indexesNode) {
            if (item == null || !item.canConvertToInt()) {
                continue;
            }
            int value = item.intValue();
            if (value < 0) {
                continue;
            }
            values.add(value);
        }
        return new ArrayList<>(values);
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

    private List<Integer> defaultEvidenceIndexes(List<TranscriptSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        return segments.stream()
                .limit(3)
                .map(TranscriptSegment::getSegmentIndex)
                .filter(index -> index != null && index >= 0)
                .toList();
    }

    public record PlannerOutput(
            List<PlanTopic> topics,
            List<Integer> evidenceSegmentIndexes,
            List<String> openQuestions,
            String rawOutput,
            JsonNode structuredJson
    ) {
    }

    public record PlanTopic(
            String topic,
            List<Integer> evidenceSegmentIndexes,
            List<String> pendingQuestions
    ) {
    }
}
