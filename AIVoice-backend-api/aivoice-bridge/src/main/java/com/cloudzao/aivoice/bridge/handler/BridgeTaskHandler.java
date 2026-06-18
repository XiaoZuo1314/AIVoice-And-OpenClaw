package com.cloudzao.aivoice.bridge.handler;

import com.cloudzao.aivoice.bridge.service.LocalGatewayClient;
import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.WebSocketSession;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 处理 Relay 经 WebSocket 下发的任务，单线程串行执行并回传结果。
 * <p>
 * v2.0：流式任务在 {@code TASK_DONE} 帧携带 {@link TokenUsagePayload}，避免 usage 断链。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Slf4j
@RequiredArgsConstructor
public class BridgeTaskHandler {

    private final LocalGatewayClient localGatewayClient;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bridge-task-worker");
        t.setDaemon(true);
        return t;
    });

    /**
     * 接收 TASK_CHAT / TASK_MODELS，提交到单线程 worker 异步处理。
     *
     * @param session  WebSocket 会话（仅用于日志）
     * @param codec    消息编解码
     * @param message  入站 Bridge 消息
     * @param outbound 出站 JSON 发送回调
     */
    public void handleMessage(WebSocketSession session, RelayMessageCodec codec, BridgeMessage message,
                             Consumer<String> outbound) {
        BridgeMessageType type = message.messageType();
        if (type != BridgeMessageType.TASK_CHAT && type != BridgeMessageType.TASK_MODELS) {
            return;
        }
        executor.submit(() -> processTask(session, codec, message, outbound));
    }

    private void processTask(
            WebSocketSession session,
            RelayMessageCodec codec,
            BridgeMessage message,
            Consumer<String> outbound) {
        try {
            if (message.messageType() == BridgeMessageType.TASK_CHAT) {
                handleChat(codec, message, outbound);
            } else if (message.messageType() == BridgeMessageType.TASK_MODELS) {
                handleModels(codec, message, outbound);
            }
        } catch (Exception e) {
            log.error("Bridge task failed", e);
            if (message.messageType() == BridgeMessageType.TASK_CHAT) {
                TaskChatPayload chat = codec.payloadAs(message, TaskChatPayload.class);
                sendError(codec, outbound, chat.taskId(), "BRIDGE_INTERNAL", e.getMessage(), 500, null);
            } else if (message.messageType() == BridgeMessageType.TASK_MODELS) {
                TaskModelsPayload models = codec.payloadAs(message, TaskModelsPayload.class);
                sendError(codec, outbound, models.taskId(), "BRIDGE_INTERNAL", e.getMessage(), 500, null);
            }
        }
    }

    private void handleChat(RelayMessageCodec codec, BridgeMessage message, Consumer<String> outbound) {
        TaskChatPayload task = codec.payloadAs(message, TaskChatPayload.class);
        try {
            if (task.stream()) {
                AtomicReference<TokenUsagePayload> streamUsage = new AtomicReference<>();
                localGatewayClient.chatStream(
                        task.model(),
                        task.systemPrompt(),
                        task.message(),
                        task.temperature(),
                        task.openclawSessionKey(),
                        delta -> sendChunk(codec, outbound, task.taskId(), delta),
                        detail -> streamUsage.set(TokenUsagePayload.fromDetail(detail)));
                sendDone(codec, outbound, task.taskId(), task.model(), streamUsage.get());
            } else {
                LocalGatewayClient.GatewayChatResult result = localGatewayClient.chatSync(
                        task.model(),
                        task.systemPrompt(),
                        task.message(),
                        task.temperature(),
                        task.openclawSessionKey());
                TaskResultPayload payload = new TaskResultPayload(
                        task.taskId(), result.model(), result.reply(), result.usage());
                outbound.accept(codec.encode(BridgeMessage.of(BridgeMessageType.TASK_RESULT, codec.toJsonNode(payload))));
            }
        } catch (OpenClawException ex) {
            handleOpenClawException(codec, outbound, task.taskId(), ex);
        }
    }

    private void handleModels(RelayMessageCodec codec, BridgeMessage message, Consumer<String> outbound) {
        TaskModelsPayload task = codec.payloadAs(message, TaskModelsPayload.class);
        try {
            String body = localGatewayClient.listModelsRaw();
            TaskModelsResultPayload payload = new TaskModelsResultPayload(task.taskId(), body);
            outbound.accept(codec.encode(
                    BridgeMessage.of(BridgeMessageType.TASK_MODELS_RESULT, codec.toJsonNode(payload))));
        } catch (OpenClawException ex) {
            handleOpenClawException(codec, outbound, task.taskId(), ex);
        }
    }

    private void sendChunk(RelayMessageCodec codec, Consumer<String> outbound, String taskId, String delta) {
        TaskChunkPayload payload = new TaskChunkPayload(taskId, delta);
        outbound.accept(codec.encode(BridgeMessage.of(BridgeMessageType.TASK_CHUNK, codec.toJsonNode(payload))));
    }

    private void sendDone(
            RelayMessageCodec codec,
            Consumer<String> outbound,
            String taskId,
            String model,
            TokenUsagePayload usage) {
        TaskDonePayload payload = new TaskDonePayload(taskId, model, usage);
        outbound.accept(codec.encode(BridgeMessage.of(BridgeMessageType.TASK_DONE, codec.toJsonNode(payload))));
    }

    private void sendError(
            RelayMessageCodec codec,
            Consumer<String> outbound,
            String taskId,
            String code,
            String message,
            int status,
            String upstreamBody) {
        TaskErrorPayload payload = new TaskErrorPayload(taskId, code, message, status, upstreamBody);
        outbound.accept(codec.encode(BridgeMessage.of(BridgeMessageType.TASK_ERROR, codec.toJsonNode(payload))));
    }

    public void handleOpenClawException(
            RelayMessageCodec codec,
            Consumer<String> outbound,
            String taskId,
            OpenClawException ex) {
        sendError(codec, outbound, taskId, "GATEWAY_UPSTREAM", ex.getMessage(), ex.getStatus(), ex.getUpstreamBody());
    }
}
