package com.aimeeting.platform.ai.provider.aliyun;

import com.aimeeting.platform.ai.config.AsrProperties;
import com.aimeeting.platform.ai.domain.AsrRequest;
import com.aimeeting.platform.ai.domain.AsrResult;
import com.aimeeting.platform.ai.provider.AsrProvider;
import com.aimeeting.platform.common.exception.AiProviderException;
import com.aimeeting.platform.common.exception.BusinessException;
import com.fasterxml.jackson.annotation.JsonProperty;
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

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

@Component
public class AliyunQwenAsrProvider implements AsrProvider {

    private static final String PROVIDER_NAME = "aliyun-qwen";
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    private final AsrProperties asrProperties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public AliyunQwenAsrProvider(AsrProperties asrProperties, ObjectMapper objectMapper) {
        this.asrProperties = asrProperties;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(toMillis(asrProperties.getConnectTimeout()));
        requestFactory.setReadTimeout(toMillis(asrProperties.getReadTimeout()));

        this.restClient = RestClient.builder()
                .baseUrl(asrProperties.getBaseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public AsrResult transcribe(AsrRequest request) {
        validateRequest(request);
        String audioData = resolveAudioData(request);
        String language = resolveLanguageOption(request.language());

        ChatCompletionRequest payload = new ChatCompletionRequest(
                asrProperties.getModelId(),
                List.of(new Message("user", List.of(
                        new AudioContent("input_audio", new AudioInput(audioData))
                ))),
                false,
                new AsrOptions(
                        asrProperties.getEnableInverseTextNormalization(),
                        language
                )
        );

        try {
            JsonNode response = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + asrProperties.getApiKey())
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);

            if (response == null) {
                throw new AiProviderException("ASR_PROVIDER_ERROR", "Empty response from Aliyun ASR", true);
            }

            String transcript = extractTranscriptText(response);
            if (!StringUtils.hasText(transcript)) {
                throw new AiProviderException("ASR_PROVIDER_ERROR", "Aliyun ASR response transcript is empty", true);
            }

            AsrResult.Segment segment = new AsrResult.Segment(
                    0,
                    0,
                    0,
                    transcript
            );
            return new AsrResult(
                    PROVIDER_NAME,
                    transcript,
                    language == null ? "auto" : language,
                    null,
                    List.of(segment),
                    response.toString()
            );
        } catch (ResourceAccessException ex) {
            throw new AiProviderException("ASR_TIMEOUT", "Aliyun ASR timeout/network error", true, ex);
        } catch (HttpStatusCodeException ex) {
            throw mapHttpException(ex);
        }
    }

    private void validateRequest(AsrRequest request) {
        if (!StringUtils.hasText(asrProperties.getApiKey())) {
            throw new BusinessException("ASR_API_KEY_MISSING", "ASR_API_KEY is required");
        }
        if (request == null || !StringUtils.hasText(request.fileUrl())) {
            throw new BusinessException("ASR_INPUT_MISSING", "ASR fileUrl is required");
        }
    }

    private String resolveAudioData(AsrRequest request) {
        String fileUrl = request.fileUrl().trim();
        if (isRemoteUrl(fileUrl) || fileUrl.startsWith("data:")) {
            return fileUrl;
        }

        try {
            Path path = resolveLocalPath(fileUrl);
            byte[] bytes = Files.readAllBytes(path);
            if (bytes.length == 0) {
                throw new AiProviderException("ASR_FILE_EMPTY", "Audio file is empty", false);
            }
            if (bytes.length > MAX_FILE_BYTES) {
                throw new AiProviderException("ASR_FILE_TOO_LARGE", "Audio file exceeds 10MB limit", false);
            }
            String mimeType = resolveMimeType(path, request.mimeType());
            return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (AiProviderException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new AiProviderException("ASR_FILE_READ_FAILED", "Failed to read local audio file", false, ex);
        }
    }

    private Path resolveLocalPath(String fileUrl) {
        try {
            if (fileUrl.startsWith("file://")) {
                return Paths.get(URI.create(fileUrl));
            }
            return Paths.get(fileUrl);
        } catch (Exception ex) {
            throw new AiProviderException("ASR_FILE_PATH_INVALID", "Invalid local file path: " + fileUrl, false, ex);
        }
    }

    private boolean isRemoteUrl(String value) {
        return value.startsWith("http://") || value.startsWith("https://");
    }

    private String resolveMimeType(Path path, String mimeHint) throws IOException {
        if (StringUtils.hasText(mimeHint)) {
            return normalizeMimeType(mimeHint);
        }
        String mimeType = Files.probeContentType(path);
        return StringUtils.hasText(mimeType) ? normalizeMimeType(mimeType) : "audio/wav";
    }

    private String normalizeMimeType(String mimeType) {
        String value = mimeType.trim().toLowerCase();
        return switch (value) {
            case "audio/x-m4a", "audio/m4a" -> "audio/mp4";
            case "audio/mp3" -> "audio/mpeg";
            default -> mimeType.trim();
        };
    }

    private String resolveLanguageOption(String requestLanguage) {
        if (StringUtils.hasText(requestLanguage) && !"auto".equalsIgnoreCase(requestLanguage)) {
            return requestLanguage.trim().toLowerCase();
        }
        if (StringUtils.hasText(asrProperties.getLanguageHint())
                && !"auto".equalsIgnoreCase(asrProperties.getLanguageHint())) {
            return asrProperties.getLanguageHint().trim().toLowerCase();
        }
        return null;
    }

    private String extractTranscriptText(JsonNode response) {
        JsonNode contentNode = response.path("choices").path(0).path("message").path("content");
        if (contentNode.isTextual()) {
            return contentNode.asText();
        }
        if (contentNode.isArray() && !contentNode.isEmpty()) {
            JsonNode first = contentNode.get(0);
            if (first.has("text")) {
                return first.path("text").asText();
            }
            if (first.isTextual()) {
                return first.asText();
            }
        }
        return null;
    }

    private AiProviderException mapHttpException(HttpStatusCodeException ex) {
        HttpStatusCode statusCode = ex.getStatusCode();
        int code = statusCode.value();
        String body = ex.getResponseBodyAsString();
        String suffix = StringUtils.hasText(body) ? " | body: " + body : "";
        if (code == 401 || code == 403) {
            return new AiProviderException("ASR_AUTH_FAILED", "Aliyun ASR auth failed" + suffix, false, ex);
        }
        if (code == 429 || code >= 500) {
            return new AiProviderException("ASR_PROVIDER_ERROR", "Aliyun ASR temporary error: " + code + suffix, true, ex);
        }
        return new AiProviderException("ASR_PROVIDER_ERROR", "Aliyun ASR request rejected: " + code + suffix, false, ex);
    }

    private int toMillis(Duration duration) {
        long millis = duration.toMillis();
        if (millis <= 0) {
            return 1_000;
        }
        return (int) Math.min(millis, Integer.MAX_VALUE);
    }

    private record ChatCompletionRequest(
            @JsonProperty("model") String model,
            @JsonProperty("messages") List<Message> messages,
            @JsonProperty("stream") Boolean stream,
            @JsonProperty("asr_options") AsrOptions asrOptions
    ) {
    }

    private record Message(
            @JsonProperty("role") String role,
            @JsonProperty("content") List<AudioContent> content
    ) {
    }

    private record AudioContent(
            @JsonProperty("type") String type,
            @JsonProperty("input_audio") AudioInput inputAudio
    ) {
    }

    private record AudioInput(
            @JsonProperty("data") String data
    ) {
    }

    private record AsrOptions(
            @JsonProperty("enable_itn") Boolean enableItn,
            @JsonProperty("language") String language
    ) {
    }
}
