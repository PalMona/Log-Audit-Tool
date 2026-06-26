package com.valtech.logaudit.analyzer;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.valtech.logaudit.model.AuditFinding;
import com.valtech.logaudit.model.LogStatement;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Sends extracted log statements to the Claude AI API for analysis
 * across all five quality rules.
 *
 * Logs are batched to minimise API calls while staying within token limits.
 * Each batch contains up to BATCH_SIZE log statements with full context.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiAnalysisEngine {

    private static final int BATCH_SIZE = 10;
    private static final String API_URL = "https://api.anthropic.com/v1/messages";
    private static final String MODEL = "claude-sonnet-4-6";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    @Value("${logaudit.anthropic.api-key}")
    private String apiKey;

    private final ObjectMapper objectMapper;

    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build();

    /**
     * Analyse all extracted log statements.
     * Processes them in batches grouped by call flow key so the AI has
     * context about sibling logs in the same method chain.
     */
    public List<AuditFinding> analyse(List<LogStatement> statements) throws IOException {
        // Group by call flow key so duplicate detection sees sibling logs together
        Map<String, List<LogStatement>> grouped = statements.stream()
                .collect(Collectors.groupingBy(LogStatement::getCallFlowKey));

        List<AuditFinding> allFindings = new ArrayList<>();

        for (Entry<String, List<LogStatement>> entry : grouped.entrySet()) {
            List<LogStatement> group = entry.getValue();
            // Split large groups into batches
            for (int i = 0; i < group.size(); i += BATCH_SIZE) {
                List<LogStatement> batch = group.subList(i, Math.min(i + BATCH_SIZE, group.size()));
                log.debug("Analysing batch of {} logs from {}", batch.size(), entry.getKey());
                allFindings.addAll(analyseBatch(batch));
            }
        }

        return allFindings;
    }

    // ── Batch analysis ───────────────────────────────────────────────────────

    private List<AuditFinding> analyseBatch(List<LogStatement> batch) throws IOException {
        String prompt = buildPrompt(batch);
        String responseJson = callClaudeApi(prompt);
        return parseFindings(responseJson, batch);
    }

    // ── Prompt construction ──────────────────────────────────────────────────

    private String buildPrompt(List<LogStatement> batch) {
        StringBuilder sb = new StringBuilder();

        sb.append("""
                You are a senior Java developer performing a log quality audit on a Spring Boot application \
                that uses slf4j with log4j.
                
                Analyse the following log statements and return your findings as a JSON array. \
                Each element must correspond to the log at the same index (0-based).
                
                Evaluate each log for ALL FIVE rules:
                
                RULE 1 — DUPLICATE: Is this log semantically equivalent to another log in the same call flow? \
                Duplicates give wrong aggregate information and inflate log volume.
                
                RULE 2 — INTERNAL LEAKAGE: Does this log expose internal implementation details that should \
                not appear in production logs? Examples: full package paths, internal class names, raw stack \
                traces logged at INFO/DEBUG, field-level object dumps.
                
                RULE 3 — UNNECESSARY NOISE: Does this log add zero diagnostic value? Examples: entry/exit \
                logs that repeat the method signature with no useful state, logs inside tight loops with no \
                sampling, debug statements left from development.
                
                RULE 4 — WRONG LOG LEVEL: Is the level mismatched to the event's severity?
                Rules of thumb:
                - ERROR: any caught exception, failed external call, data integrity issue
                - WARN: recoverable condition, unexpected-but-handled state, deprecated usage
                - INFO: significant business event, service startup/shutdown, major state change
                - DEBUG: request/response payloads, branch decisions, intermediate values
                - TRACE: very high frequency, loop internals, low-level protocol detail
                
                RULE 5 — POOR MESSAGE QUALITY: Is the message vague, missing context, or logging too \
                much/too little? Check: method name present where helpful, only necessary parameters \
                logged, message is human-readable and actionable.
                
                Return ONLY a JSON array — no preamble, no markdown fences. Each element:
                {
                  "index": <int>,
                  "isDuplicate": <bool>,
                  "duplicateOf": "<file:line or null>",
                  "leaksInternalStructure": <bool>,
                  "leakageDetail": "<string or null>",
                  "isUnnecessary": <bool>,
                  "unnecessaryReason": "<string or null>",
                  "hasWrongLevel": <bool>,
                  "currentLevel": "<string>",
                  "recommendedLevel": "<string>",
                  "levelReason": "<string or null>",
                  "hasPoorMessageQuality": <bool>,
                  "qualityIssues": ["MISSING_METHOD_NAME"|"EXCESSIVE_PARAMS"|"VAGUE_MESSAGE"|"NO_CONTEXT"|"PII_RISK"],
                  "suggestedReplacement": "<full corrected log line or REMOVE>",
                  "explanation": "<brief explanation of all issues found>",
                  "overallSeverity": "HIGH"|"MEDIUM"|"LOW"|"OK"
                }
                
                Log statements to analyse:
                """);

        for (int i = 0; i < batch.size(); i++) {
            LogStatement s = batch.get(i);
            sb.append("\n--- Log #").append(i).append(" ---\n");
            sb.append("File: ").append(s.getFilePath()).append(":").append(s.getLineNumber()).append("\n");
            sb.append("Class: ").append(s.getFullyQualifiedClassName()).append("\n");
            sb.append("Method: ").append(s.getMethodName()).append("\n");
            sb.append("Level: ").append(s.getLogLevel()).append("\n");
            sb.append("Message template: ").append(s.getMessageTemplate()).append("\n");
            sb.append("Arguments: ").append(s.getArgumentExpressions()).append("\n");
            sb.append("In exception handler: ").append(s.isInsideExceptionHandler()).append("\n");
            if (s.getCaughtExceptionVariable() != null) {
                sb.append("Caught exception variable: ").append(s.getCaughtExceptionVariable()).append("\n");
            }
            sb.append("Call depth in method: ").append(s.getCallDepth()).append("\n");
            sb.append("Surrounding context:\n").append(s.getSurroundingContext()).append("\n");
        }

        return sb.toString();
    }

    // ── API call ─────────────────────────────────────────────────────────────

    private String callClaudeApi(String userPrompt) throws IOException {
        Map<String, Object> body = Map.of(
                "model", MODEL,
                "max_tokens", 4096,
                "messages", List.of(
                        Map.of("role", "user", "content", userPrompt)
                )
        );

        String requestBody = objectMapper.writeValueAsString(body);

        Request request = new Request.Builder()
                .url(API_URL)
                .post(RequestBody.create(requestBody, JSON))
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("Content-Type", "application/json")
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "no body";
                throw new IOException("Claude API error " + response.code() + ": " + errorBody);
            }
            String responseBody = response.body().string();
            Map<String, Object> parsed = objectMapper.readValue(responseBody, new TypeReference<>() {});
            List<Map<String, Object>> content = (List<Map<String, Object>>) parsed.get("content");
            return (String) content.get(0).get("text");
        }
    }

    // ── Response parsing ─────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private List<AuditFinding> parseFindings(String json, List<LogStatement> batch) {
        List<AuditFinding> findings = new ArrayList<>();
        try {
            // Strip any accidental markdown fences
            String clean = json.trim()
                    .replaceAll("^```json\\s*", "")
                    .replaceAll("```$", "")
                    .trim();

            List<Map<String, Object>> rawList = objectMapper.readValue(clean, new TypeReference<>() {});

            for (Map<String, Object> raw : rawList) {
                int index = (int) raw.getOrDefault("index", 0);
                if (index >= batch.size()) continue;
                LogStatement source = batch.get(index);

                List<String> qualityIssues = (List<String>) raw.getOrDefault("qualityIssues", List.of());

                AuditFinding finding = AuditFinding.builder()
                        .source(source)
                        .overallSeverity(parseSeverity((String) raw.get("overallSeverity")))
                        .isDuplicate(bool(raw, "isDuplicate"))
                        .duplicateOf((String) raw.get("duplicateOf"))
                        .leaksInternalStructure(bool(raw, "leaksInternalStructure"))
                        .leakageDetail((String) raw.get("leakageDetail"))
                        .isUnnecessary(bool(raw, "isUnnecessary"))
                        .unnecessaryReason((String) raw.get("unnecessaryReason"))
                        .hasWrongLevel(bool(raw, "hasWrongLevel"))
                        .currentLevel((String) raw.getOrDefault("currentLevel", source.getLogLevel()))
                        .recommendedLevel((String) raw.getOrDefault("recommendedLevel", source.getLogLevel()))
                        .levelReason((String) raw.get("levelReason"))
                        .hasPoorMessageQuality(bool(raw, "hasPoorMessageQuality"))
                        .qualityIssues(qualityIssues)
                        .suggestedReplacement((String) raw.get("suggestedReplacement"))
                        .explanation((String) raw.get("explanation"))
                        .build();

                findings.add(finding);
            }
        } catch (Exception e) {
            log.error("Failed to parse AI response: {}", e.getMessage());
            log.debug("Raw AI response was: {}", json);
            // Return partial results rather than failing the whole audit
        }
        return findings;
    }

    private boolean bool(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v instanceof Boolean ? (Boolean) v : Boolean.parseBoolean(String.valueOf(v));
    }

    private AuditFinding.Severity parseSeverity(String s) {
        if (s == null) return AuditFinding.Severity.LOW;
        try {
            return AuditFinding.Severity.valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return AuditFinding.Severity.LOW;
        }
    }
}
