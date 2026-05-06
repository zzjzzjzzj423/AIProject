package com.aimeeting.platform.ai.provider.siliconflow;

import com.aimeeting.platform.ai.config.LlmProperties;
import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.provider.LlmProvider;
import com.aimeeting.platform.common.exception.AiProviderException;
import com.aimeeting.platform.common.exception.BusinessException;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Component
public class SiliconFlowLlmProvider implements LlmProvider {

    private static final String PROVIDER_NAME = "siliconflow";

    private final LlmProperties llmProperties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public SiliconFlowLlmProvider(LlmProperties llmProperties, ObjectMapper objectMapper) {
        this.llmProperties = llmProperties;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(toMillis(llmProperties.getConnectTimeout()));
        requestFactory.setReadTimeout(toMillis(llmProperties.getReadTimeout()));

        this.restClient = RestClient.builder()
                .baseUrl(llmProperties.getBaseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public LlmResult analyze(LlmRequest request) {
        validateRequest(request);

        List<Message> messages = buildMessages(request);
        ChatCompletionsRequest payload = new ChatCompletionsRequest(
                llmProperties.getModelId(),
                messages,
                llmProperties.getTemperature(),
                llmProperties.getMaxTokens(),
                new ResponseFormat("json_object")
        );

        try {
            JsonNode response = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + llmProperties.getApiKey())
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);

            if (response == null) {
                throw new AiProviderException("LLM_PROVIDER_ERROR", "Empty response from SiliconFlow", true);
            }

            String rawOutput = extractMessageContent(response);
            JsonNode structuredJson = parseJsonContent(rawOutput);
            JsonNode usage = response.path("usage");

            return new LlmResult(
                    PROVIDER_NAME,
                    llmProperties.getModelId(),
                    StringUtils.hasText(request.schemaVersion()) ? request.schemaVersion() : "v0.1",
                    structuredJson,
                    rawOutput,
                    nullableInt(usage.path("prompt_tokens")),
                    nullableInt(usage.path("completion_tokens")),
                    nullableInt(usage.path("total_tokens"))
            );
        } catch (ResourceAccessException ex) {
            throw new AiProviderException("LLM_PROVIDER_TIMEOUT", "SiliconFlow timeout/network error", true, ex);
        } catch (HttpStatusCodeException ex) {
            throw mapHttpException(ex);
        } catch (JsonProcessingException ex) {
            throw new AiProviderException("LLM_SCHEMA_INVALID", "LLM output is not valid JSON", true, ex);
        }
    }

    private void validateRequest(LlmRequest request) {
        if (!StringUtils.hasText(llmProperties.getApiKey())) {
            throw new BusinessException("LLM_API_KEY_MISSING", "LLM_API_KEY is required");
        }
        if (!StringUtils.hasText(request.transcriptText()) && !StringUtils.hasText(request.userPrompt())) {
            throw new BusinessException("LLM_INPUT_MISSING", "Either transcriptText or userPrompt must be provided");
        }
    }

    private List<Message> buildMessages(LlmRequest request) {
        List<Message> messages = new ArrayList<>();
        if (StringUtils.hasText(request.systemPrompt())) {
            messages.add(new Message("system", request.systemPrompt().trim()));
        } else {
            messages.add(new Message("system", defaultSystemPrompt(request.schemaVersion())));
        }

        StringBuilder userContentBuilder = new StringBuilder();
        if (StringUtils.hasText(request.userPrompt())) {
            userContentBuilder.append(request.userPrompt().trim());
        }
        if (StringUtils.hasText(request.transcriptText())) {
            if (userContentBuilder.length() > 0) {
                userContentBuilder.append("\n\n");
            }
            userContentBuilder.append("会议转写文本：\n");
            userContentBuilder.append(request.transcriptText().trim());
        }

        messages.add(new Message("user", userContentBuilder.toString()));
        return messages;
    }

    private String defaultSystemPrompt(String schemaVersion) {
        String version = StringUtils.hasText(schemaVersion) ? schemaVersion : "v0.1";
        return "你是中文销售会议分析助手。只输出合法 JSON，不要 Markdown。schema_version=" + version + "。"
                + "必须包含字段：summary, customer_needs, action_items, intention_level, risk_tags, suggestions。"
                + "约束：1) 除 intention_level 外，所有自然语言字段必须使用简体中文；"
                + "2) intention_level 只能是 HIGH/MEDIUM/LOW；"
                + "3) action_items 必须是数组，元素包含 content/owner/deadline；"
                + "4) risk_tags 必须是中文字符串数组。";
    }

    private String extractMessageContent(JsonNode response) {
        JsonNode choices = response.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new AiProviderException("LLM_PROVIDER_ERROR", "SiliconFlow response missing choices", true);
        }

        String content = choices.path(0).path("message").path("content").asText(null);
        if (!StringUtils.hasText(content)) {
            throw new AiProviderException("LLM_PROVIDER_ERROR", "SiliconFlow response content is empty", true);
        }
        return content;
    }

    private JsonNode parseJsonContent(String content) throws JsonProcessingException {
        String cleaned = content.trim();
        if (cleaned.startsWith("```")) {
            int firstLineBreak = cleaned.indexOf('\n');
            int lastFence = cleaned.lastIndexOf("```");
            if (firstLineBreak >= 0 && lastFence > firstLineBreak) {
                cleaned = cleaned.substring(firstLineBreak + 1, lastFence).trim();
            }
        }
        return objectMapper.readTree(cleaned);
    }

    private AiProviderException mapHttpException(HttpStatusCodeException ex) {
        HttpStatusCode statusCode = ex.getStatusCode();
        int code = statusCode.value();
        if (code == 401 || code == 403) {
            return new AiProviderException("LLM_AUTH_FAILED", "SiliconFlow auth failed", false, ex);
        }
        if (code == 429 || code >= 500) {
            return new AiProviderException("LLM_PROVIDER_ERROR", "SiliconFlow temporary error: " + code, true, ex);
        }
        return new AiProviderException("LLM_PROVIDER_ERROR", "SiliconFlow request rejected: " + code, false, ex);
    }

    private Integer nullableInt(JsonNode node) {
        return node != null && node.isNumber() ? node.intValue() : null;
    }

    private int toMillis(Duration duration) {
        long millis = duration.toMillis();
        if (millis <= 0) {
            return 1_000;
        }
        return (int) Math.min(millis, Integer.MAX_VALUE);
    }

    private record ChatCompletionsRequest(
            @JsonProperty("model") String model,
            @JsonProperty("messages") List<Message> messages,
            @JsonProperty("temperature") Double temperature,
            @JsonProperty("max_tokens") Integer maxTokens,
            @JsonProperty("response_format") ResponseFormat responseFormat
    ) {
    }

    private record Message(
            @JsonProperty("role") String role,
            @JsonProperty("content") String content
    ) {
    }

    private record ResponseFormat(
            @JsonProperty("type") String type
    ) {
    }
}
