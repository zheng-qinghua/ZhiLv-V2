package com.zhilv.service;

import com.zhilv.ai.ChatAiClient;
import com.zhilv.common.BusinessException;
import com.zhilv.common.LogUtil;
import com.zhilv.dto.ChatTurnRequest;
import com.zhilv.dto.ChatTurnResponse;
import com.zhilv.dto.TripPlan;
import com.zhilv.entity.ChatMessage;
import com.zhilv.entity.ChatSession;
import com.zhilv.entity.Trip;
import com.zhilv.repository.ChatMessageRepository;
import com.zhilv.repository.ChatSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * 对话会话业务(M2):
 *  - createSession:建一个"对话式规划"会话(归属当前用户)。
 *  - send:收用户消息 → 落 chat_messages → 转发 ai-service /chat(thread=会话id) → 落 AI 回复。
 * 规则:会话归属判定在这里做(拿别人的 sessionId 一律按不存在处理)。
 * 说明:真正的"对话状态"在 ai-service 侧(Redis)维护;这里只做会话归属与消息落库。
 * M4:confirm 生成那轮,ai-service 返回完整 TripPlan,这里落库成 CHAT 来源行程,
 *     并把已落库行程随响应带回,前端据此跳结果页。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    /** 流式输出回调:controller 拿到后直接写 SSE,不在后端另开线程。 */
    @FunctionalInterface
    public interface ChatStreamSink {
        void emit(String event, String data) throws Exception;
    }

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatAiClient chatAiClient;
    private final TripService tripService;
    private final ObjectMapper objectMapper;

    public ChatService(ChatSessionRepository chatSessionRepository,
                       ChatMessageRepository chatMessageRepository,
                       ChatAiClient chatAiClient,
                       TripService tripService,
                       ObjectMapper objectMapper) {
        this.chatSessionRepository = chatSessionRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.chatAiClient = chatAiClient;
        this.tripService = tripService;
        this.objectMapper = objectMapper;
    }

    public ChatSession createSession(Long userId) {
        ChatSession session = new ChatSession();
        session.setUserId(userId);
        session.setTitle("对话规划");
        ChatSession saved = chatSessionRepository.save(session);
        log.info("[chat] 新建会话 session={} user={}", saved.getId(), userId);
        return saved;
    }

    public ChatTurnResponse send(Long userId, Long sessionId, ChatTurnRequest req) {
        ChatSession session = chatSessionRepository.findById(sessionId)
                .orElseThrow(() -> new BusinessException(404, "会话不存在"));
        if (!userId.equals(session.getUserId())) {
            log.warn("[chat] 会话归属不符 session={} user={} owner={}", sessionId, userId, session.getUserId());
            throw new BusinessException(404, "会话不存在");
        }

        boolean confirm = req.action() != null && "confirm".equalsIgnoreCase(req.action().trim());
        // confirm 是点按钮触发的"生成指令",不产生用户气泡,也不落 USER 消息
        String message = confirm ? "" : (req.message() == null ? "" : req.message());
        long started = System.currentTimeMillis();
        log.info("[chat] 一轮开始 user={} session={} action={} 消息={}", userId, sessionId,
                confirm ? "confirm" : "chat", LogUtil.abbr(message, 200));
        if (!confirm && !message.isBlank()) {
            saveMessage(sessionId, "USER", message);
        }

        ChatTurnResponse resp = chatAiClient.chat(sessionId, message,
                confirm ? "confirm" : "chat");

        String reply = resp.reply();
        log.info("[chat] AI 返回 session={} status={} intent={} ready={} 回复={}", sessionId,
                resp.status(), resp.intent(), resp.ready(), LogUtil.abbr(reply, 200));
        if (reply != null && !reply.isBlank()) {
            saveMessage(sessionId, "ASSISTANT", reply);
        }

        // M4:生成闭环 —— 把 ai 返回的 TripPlan 落库成 CHAT 行程,随响应带回给前端
        if ("generated".equalsIgnoreCase(resp.status()) && resp.plan() != null) {
            TripPlan plan = objectMapper.convertValue(resp.plan(), TripPlan.class);
            Trip trip = tripService.createFromPlan(userId, plan);
            log.info("[chat] 一轮结束 session={} 行程落库 trip={} 总耗时={}ms", sessionId,
                    trip.getId(), System.currentTimeMillis() - started);
            return new ChatTurnResponse(resp.reply(), resp.status(), resp.ready(),
                    resp.params(), null, trip, resp.lowBudget(), resp.minBudget(), resp.intent());
        }
        log.debug("[chat] 一轮结束 session={} 总耗时={}ms", sessionId, System.currentTimeMillis() - started);
        return resp;
    }

    /**
     * 流式对话轮:后端先落用户消息,再把 ai-service 的进度事件实时转发给前端,
     * 最终结果返回后补落 AI 回复,并在生成成功时落库行程。
     */
    public void streamSend(Long userId, Long sessionId, ChatTurnRequest req, ChatStreamSink sink) {
        try {
            ChatSession session = chatSessionRepository.findById(sessionId)
                    .orElseThrow(() -> new BusinessException(404, "会话不存在"));
            if (!userId.equals(session.getUserId())) {
                log.warn("[chat-stream] 会话归属不符 session={} user={} owner={}", sessionId,
                        userId, session.getUserId());
                throw new BusinessException(404, "会话不存在");
            }

            boolean confirm = req.action() != null && "confirm".equalsIgnoreCase(req.action().trim());
            String message = confirm ? "" : (req.message() == null ? "" : req.message());
            long started = System.currentTimeMillis();
            log.info("[chat-stream] 一轮开始 user={} session={} action={} 消息={}", userId,
                    sessionId, confirm ? "confirm" : "chat", LogUtil.abbr(message, 200));
            if (!confirm && !message.isBlank()) {
                saveMessage(sessionId, "USER", message);
            }

            final ChatTurnResponse[] holder = new ChatTurnResponse[1];
            chatAiClient.streamChat(
                    sessionId,
                    message,
                    confirm ? "confirm" : "chat",
                    progress -> {
                        try {
                            sink.emit("progress", objectMapper.writeValueAsString(progress));
                        } catch (Exception ignored) {
                            // 客户端断开时不再发送进度
                        }
                    },
                    response -> holder[0] = response
            );

            ChatTurnResponse resp = holder[0];
            if (resp == null) {
                throw new BusinessException(502, "AI 对话流未返回最终结果");
            }

            String reply = resp.reply();
            log.info("[chat-stream] AI 返回 session={} status={} intent={} ready={} 回复={}", sessionId,
                    resp.status(), resp.intent(), resp.ready(), LogUtil.abbr(reply, 200));
            if (reply != null && !reply.isBlank()) {
                saveMessage(sessionId, "ASSISTANT", reply);
            }

            ChatTurnResponse finalResponse = resp;
            if ("generated".equalsIgnoreCase(resp.status()) && resp.plan() != null) {
                TripPlan plan = objectMapper.convertValue(resp.plan(), TripPlan.class);
                Trip trip = tripService.createFromPlan(userId, plan);
                log.info("[chat-stream] 一轮结束 session={} 行程落库 trip={} 总耗时={}ms",
                        sessionId, trip.getId(), System.currentTimeMillis() - started);
                finalResponse = new ChatTurnResponse(resp.reply(), resp.status(), resp.ready(),
                        resp.params(), null, trip, resp.lowBudget(), resp.minBudget(), resp.intent());
            }

            sink.emit("final", objectMapper.writeValueAsString(finalResponse));
        } catch (Exception e) {
            log.warn("[chat-stream] 处理失败 session={}", sessionId, e);
            try {
                Map<String, Object> error = Map.of(
                        "type", "error",
                        "message", e.getMessage() == null ? "对话流处理失败" : e.getMessage()
                );
                sink.emit("error", objectMapper.writeValueAsString(error));
            } catch (Exception ignored) {
                // 客户端可能已经断开,忽略发送失败
            }
        }
    }

    private void saveMessage(Long sessionId, String role, String content) {
        ChatMessage msg = new ChatMessage();
        msg.setSessionId(sessionId);
        msg.setRole(role);
        msg.setContent(content);
        chatMessageRepository.save(msg);
    }
}
