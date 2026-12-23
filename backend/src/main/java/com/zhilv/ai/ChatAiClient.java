package com.zhilv.ai;

import com.zhilv.common.BusinessException;
import com.zhilv.common.LogUtil;
import com.zhilv.dto.ChatTurnResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Python ai-service 对话客户端(与表单生成共用 base-url)。
 * 生成行程那一轮可能长达几分钟,用 8 分钟请求超时(与前端一致),不让慢请求被提前掐断。
 */
@Service
public class ChatAiClient {

    private static final Logger log = LoggerFactory.getLogger(ChatAiClient.class);

    private final String baseUrl;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public ChatAiClient(@Value("${app.ai.base-url:http://localhost:8100}") String baseUrl,
                        ObjectMapper objectMapper) {
        this.baseUrl = (baseUrl == null ? "" : baseUrl.trim()).replaceAll("/+$", "");
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** 发一轮对话给 ai-service /chat,返回规范化结果;连不上/出错抛可读 BusinessException */
    public ChatTurnResponse chat(Long threadId, String message, String action) {
        String act = action == null || action.isBlank() ? "chat" : action;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("thread_id", threadId.toString());
        body.put("message", message == null ? "" : message);
        body.put("action", act);

        long started = System.currentTimeMillis();
        log.info("[ai-chat] 请求 session={} action={}", threadId, act);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat"))
                    .timeout(Duration.ofSeconds(480))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                log.warn("[ai-chat] 服务返回错误 session={} http={} body={}", threadId,
                        resp.statusCode(), LogUtil.abbr(resp.body(), 200));
                throw new BusinessException(502,
                        "AI 对话服务返回错误(HTTP " + resp.statusCode() + "):" + extractDetail(resp.body()));
            }
            JsonNode root = objectMapper.readTree(resp.body());
            ChatTurnResponse result = parseResponse(resp.body());
            log.info("[ai-chat] 完成 session={} status={} intent={} ready={} trace={} 回复={} 耗时={}ms",
                    threadId, result.status(), result.intent(), result.ready(), agentTrace(root),
                    LogUtil.abbr(result.reply(), 120), System.currentTimeMillis() - started);
            return result;
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[ai-chat] 请求被中断 session={} 耗时={}ms", threadId,
                    System.currentTimeMillis() - started);
            throw new BusinessException(502, "AI 对话请求被中断");
        } catch (Exception e) {
            log.warn("[ai-chat] 调用失败 session={} 耗时={}ms", threadId,
                    System.currentTimeMillis() - started, e);
            throw new BusinessException(502, "AI 对话服务(8100)连不上,请先启动 ai-service");
        }
    }

    /**
     * 流式对话:调用 ai-service /chat/stream,把进度事件和最终结果逐条回调出去。
     * 与 chat() 的区别仅在于 HTTP 响应不是一次性 JSON,而是 text/event-stream。
     */
    public void streamChat(Long threadId, String message, String action,
                           Consumer<Map<String, Object>> progressConsumer,
                           Consumer<ChatTurnResponse> finalConsumer) {
        String act = action == null || action.isBlank() ? "chat" : action;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("thread_id", threadId.toString());
        body.put("message", message == null ? "" : message);
        body.put("action", act);

        long started = System.currentTimeMillis();
        log.info("[ai-chat-stream] 请求 session={} action={}", threadId, act);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/stream"))
                    .timeout(Duration.ofSeconds(480))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<InputStream> resp = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() != 200) {
                String errorBody = readAll(resp.body());
                log.warn("[ai-chat-stream] 服务返回错误 session={} http={} body={}", threadId,
                        resp.statusCode(), LogUtil.abbr(errorBody, 200));
                throw new BusinessException(502,
                        "AI 对话服务返回错误(HTTP " + resp.statusCode() + "):" + extractDetail(errorBody));
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String payload = line.substring(5).trim();
                    if (payload.isBlank()) {
                        continue;
                    }
                    JsonNode event = objectMapper.readTree(payload);
                    String type = event.path("type").asText("");
                    if ("progress".equals(type)) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> progress = objectMapper.convertValue(event, Map.class);
                        progressConsumer.accept(progress);
                    } else if ("final".equals(type)) {
                        ChatTurnResponse result = parseResponse(event.get("data").toString());
                        log.info("[ai-chat-stream] 完成 session={} status={} intent={} ready={} 耗时={}ms",
                                threadId, result.status(), result.intent(), result.ready(),
                                System.currentTimeMillis() - started);
                        finalConsumer.accept(result);
                        return;
                    } else if ("error".equals(type)) {
                        String errorMessage = event.path("message").asText("AI 对话流处理失败");
                        throw new BusinessException(502, errorMessage);
                    }
                }
            }
            throw new BusinessException(502, "AI 对话流提前结束,未收到最终结果");
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[ai-chat-stream] 请求被中断 session={} 耗时={}ms", threadId,
                    System.currentTimeMillis() - started);
            throw new BusinessException(502, "AI 对话请求被中断");
        } catch (Exception e) {
            log.warn("[ai-chat-stream] 调用失败 session={} 耗时={}ms", threadId,
                    System.currentTimeMillis() - started, e);
            throw new BusinessException(502, "AI 对话服务(8100)连不上,请先启动 ai-service");
        }
    }

    private ChatTurnResponse parseResponse(String body) throws Exception {
        JsonNode root = objectMapper.readTree(body);
        boolean lowBudget = root.path("low_budget").asBoolean(false);
        Double minBudget = root.hasNonNull("min_budget") ? root.get("min_budget").asDouble() : null;
        return new ChatTurnResponse(
                text(root, "reply", ""),
                text(root, "status", "collecting"),
                root.hasNonNull("ready") && root.get("ready").asBoolean(false),
                nodeToParams(root.get("params")),
                nodeToParams(root.get("plan")),
                null,
                lowBudget,
                minBudget,
                text(root, "intent", null));
    }

    private String readAll(InputStream stream) {
        try {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** 本轮走过的专家顺序,如 supervisor→chitchat;仅用于日志排查 */
    private String agentTrace(JsonNode root) {
        JsonNode arr = root.get("agent_trace");
        if (arr == null || !arr.isArray() || arr.isEmpty()) {
            return "-";
        }
        List<String> names = new ArrayList<>();
        arr.forEach(n -> names.add(n.asText()));
        return String.join("→", names);
    }

    private Map<String, Object> nodeToParams(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = objectMapper.convertValue(node, Map.class);
            return map;
        } catch (Exception e) {
            return null;
        }
    }

    private String text(JsonNode root, String field, String fallback) {
        JsonNode n = root.get(field);
        return n == null || n.isNull() ? fallback : n.asText();
    }

    /** ai-service 出错时返回 {"detail":"..."},把 detail 抠出来给用户看 */
    private String extractDetail(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        try {
            String detail = objectMapper.readTree(body).path("detail").asText("");
            return detail.isBlank() ? body : detail;
        } catch (Exception e) {
            return body.length() > 200 ? body.substring(0, 200) : body;
        }
    }
}
