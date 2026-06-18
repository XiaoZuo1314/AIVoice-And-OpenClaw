package com.cloudzao.aivoice.relay.service;

import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.protocol.BridgeMessage;
import com.cloudzao.aivoice.relay.protocol.BridgeMessageType;
import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.cloudzao.aivoice.relay.protocol.TaskChatPayload;
import com.cloudzao.aivoice.relay.protocol.TaskChunkPayload;
import com.cloudzao.aivoice.relay.protocol.TaskDonePayload;
import com.cloudzao.aivoice.relay.protocol.TaskErrorPayload;
import com.cloudzao.aivoice.relay.protocol.TaskModelsPayload;
import com.cloudzao.aivoice.relay.protocol.TaskModelsResultPayload;
import com.cloudzao.aivoice.relay.protocol.TaskResultPayload;
import com.cloudzao.aivoice.relay.protocol.TokenUsagePayload;
import com.cloudzao.aivoice.relay.session.BridgeSession;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * 将聊天/模型探测任务经 WebSocket 转发到已连接的 Bridge，并等待结果。
 * <p>
 * v2.0：{@code openclawSessionKey} 随 {@link TaskChatPayload} 下发，供 Gateway 维护会话。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RelayTaskDispatcher {

    private final BridgeSessionRegistry sessionRegistry;
    private final RelayProperties properties;
    private final RelayMessageCodec codec;

    private final Map<String, CompletableFuture<TaskResultPayload>> syncTasks = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<String>> modelsTasks = new ConcurrentHashMap<>();
    private final Map<String, StreamTaskContext> streamTasks = new ConcurrentHashMap<>();

    public RelayTaskDispatcher(
            BridgeSessionRegistry sessionRegistry,
            RelayProperties properties,
            RelayMessageCodec codec) {
        this.sessionRegistry = sessionRegistry;
        this.properties = properties;
        this.codec = codec;
    }

    /**
     * 同步派发聊天任务并阻塞等待 {@code TASK_RESULT}。
     *
     * @param openclawSessionKey OpenClaw session 路由键（{@code aivoice:conv:{id}}）
     * @return 含 reply 与 usage 的任务结果
     * @throws OpenClawException Bridge 离线、超时或上游错误
     */
    public TaskResultPayload dispatchChatSync(
            String bridgeId,
            String model,
            String systemPrompt,
            String message,
            Double temperature,
            String openclawSessionKey) {
        BridgeSession bridge = requireBridge(bridgeId);
        String taskId = UUID.randomUUID().toString();
        CompletableFuture<TaskResultPayload> future = new CompletableFuture<>();
        syncTasks.put(taskId, future);
        try {
            sendTaskChat(bridge, taskId, false, model, systemPrompt, message, temperature, openclawSessionKey,
                    properties.taskTimeout().toMillis());
            return future.get(properties.taskTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            syncTasks.remove(taskId);
            throw new OpenClawException(504, "BRIDGE_TASK_TIMEOUT");
        } catch (OpenClawException e) {
            throw e;
        } catch (Exception e) {
            syncTasks.remove(taskId);
            throw new OpenClawException(500, "BRIDGE_TASK_FAILED: " + e.getMessage(), e);
        } finally {
            syncTasks.remove(taskId);
        }
    }

    /**
     * 流式派发聊天任务；增量经 {@code TASK_CHUNK}，末帧 {@code TASK_DONE} 携带 usage。
     *
     * @param openclawSessionKey 会话键
     * @param onUsage            流结束时的 Token 明细回调
     */
    public void dispatchChatStream(
            String bridgeId,
            String model,
            String systemPrompt,
            String message,
            Double temperature,
            String openclawSessionKey,
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage,
            Runnable onComplete,
            Consumer<Throwable> onError) {
        BridgeSession bridge = requireBridge(bridgeId);
        String taskId = UUID.randomUUID().toString();
        CompletableFuture<Void> doneFuture = new CompletableFuture<>();
        streamTasks.put(taskId, new StreamTaskContext(onContent, onUsage, () -> {
            onComplete.run();
            doneFuture.complete(null);
        }, onError, doneFuture));
        try {
            sendTaskChat(bridge, taskId, true, model, systemPrompt, message, temperature, openclawSessionKey,
                    properties.streamTimeout().toMillis());
            doneFuture.get(properties.streamTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            streamTasks.remove(taskId);
            onError.accept(new OpenClawException(504, "BRIDGE_STREAM_TIMEOUT"));
        } catch (OpenClawException e) {
            streamTasks.remove(taskId);
            onError.accept(e);
        } catch (Exception e) {
            streamTasks.remove(taskId);
            onError.accept(new OpenClawException(500, "BRIDGE_STREAM_FAILED: " + e.getMessage(), e));
        } finally {
            streamTasks.remove(taskId);
        }
    }

    public String dispatchModelsProbe(String bridgeId) {
        BridgeSession bridge = requireBridge(bridgeId);
        String taskId = UUID.randomUUID().toString();
        CompletableFuture<String> future = new CompletableFuture<>();
        modelsTasks.put(taskId, future);
        try {
            TaskModelsPayload payload = new TaskModelsPayload(taskId, properties.taskTimeout().toMillis());
            BridgeMessage message = BridgeMessage.of(BridgeMessageType.TASK_MODELS, codec.toJsonNode(payload));
            bridge.sendText(codec.encode(message));
            return future.get(properties.taskTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            modelsTasks.remove(taskId);
            throw new OpenClawException(504, "BRIDGE_MODELS_TIMEOUT");
        } catch (OpenClawException e) {
            throw e;
        } catch (Exception e) {
            modelsTasks.remove(taskId);
            throw new OpenClawException(500, "BRIDGE_MODELS_FAILED: " + e.getMessage(), e);
        } finally {
            modelsTasks.remove(taskId);
        }
    }

    public void handleBridgeMessage(BridgeSession session, BridgeMessage message) {
        BridgeMessageType type = message.messageType();
        switch (type) {
            case TASK_RESULT -> handleTaskResult(codec.payloadAs(message, TaskResultPayload.class));
            case TASK_CHUNK -> handleTaskChunk(codec.payloadAs(message, TaskChunkPayload.class));
            case TASK_DONE -> handleTaskDone(codec.payloadAs(message, TaskDonePayload.class));
            case TASK_ERROR -> handleTaskError(codec.payloadAs(message, TaskErrorPayload.class));
            case TASK_MODELS_RESULT -> handleModelsResult(codec.payloadAs(message, TaskModelsResultPayload.class));
            case PONG -> session.touchPong();
            default -> log.debug("Ignoring bridge message type {} from bridgeId={}", type, session.getBridgeId());
        }
    }

    private void handleTaskResult(TaskResultPayload payload) {
        CompletableFuture<TaskResultPayload> future = syncTasks.get(payload.taskId());
        if (future != null) {
            future.complete(payload);
            return;
        }
        StreamTaskContext stream = streamTasks.get(payload.taskId());
        if (stream != null && payload.reply() != null) {
            stream.onContent().accept(payload.reply());
        }
    }

    private void handleTaskChunk(TaskChunkPayload payload) {
        StreamTaskContext stream = streamTasks.get(payload.taskId());
        if (stream != null && payload.delta() != null) {
            stream.onContent().accept(payload.delta());
        }
    }

    private void handleTaskDone(TaskDonePayload payload) {
        StreamTaskContext stream = streamTasks.get(payload.taskId());
        if (stream != null) {
            if (payload.usage() != null && stream.onUsage() != null) {
                stream.onUsage().accept(toDetail(payload.usage()));
            }
            stream.onComplete().run();
            stream.doneFuture().complete(null);
        }
    }

    private void handleTaskError(TaskErrorPayload payload) {
        OpenClawException ex = toOpenClawException(payload);
        CompletableFuture<TaskResultPayload> sync = syncTasks.get(payload.taskId());
        if (sync != null) {
            sync.completeExceptionally(ex);
            return;
        }
        CompletableFuture<String> models = modelsTasks.get(payload.taskId());
        if (models != null) {
            models.completeExceptionally(ex);
            return;
        }
        StreamTaskContext stream = streamTasks.get(payload.taskId());
        if (stream != null) {
            stream.onError().accept(ex);
            stream.doneFuture().completeExceptionally(ex);
        }
    }

    private void handleModelsResult(TaskModelsResultPayload payload) {
        CompletableFuture<String> future = modelsTasks.get(payload.taskId());
        if (future != null) {
            future.complete(payload.body());
        }
    }

    private void sendTaskChat(
            BridgeSession bridge,
            String taskId,
            boolean stream,
            String model,
            String systemPrompt,
            String message,
            Double temperature,
            String openclawSessionKey,
            long deadlineMs) throws IOException {
        TaskChatPayload payload = new TaskChatPayload(
                taskId, stream, message, model, systemPrompt, temperature, deadlineMs, List.of(), openclawSessionKey);
        BridgeMessage messageFrame = BridgeMessage.of(BridgeMessageType.TASK_CHAT, codec.toJsonNode(payload));
        bridge.sendText(codec.encode(messageFrame));
    }

    private BridgeSession requireBridge(String bridgeId) {
        if (bridgeId == null || bridgeId.isBlank()) {
            throw new OpenClawException(400, "BRIDGE_ID_REQUIRED");
        }
        return sessionRegistry.getByBridgeId(bridgeId)
                .orElseThrow(() -> new OpenClawException(503, "BRIDGE_OFFLINE"));
    }

    private OpenClawException toOpenClawException(TaskErrorPayload payload) {
        int status = payload.upstreamStatus() != null ? payload.upstreamStatus() : 502;
        String body = payload.upstreamBody() != null ? payload.upstreamBody() : payload.message();
        return new OpenClawException(status, body);
    }

    private static TokenUsageDetail toDetail(TokenUsagePayload usage) {
        return new TokenUsageDetail(
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadTokens(),
                usage.cacheWriteTokens(),
                usage.totalTokens(),
                null);
    }

    private record StreamTaskContext(
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage,
            Runnable onComplete,
            Consumer<Throwable> onError,
            CompletableFuture<Void> doneFuture
    ) {
    }
}
