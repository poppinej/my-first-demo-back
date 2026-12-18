package com.learn.app.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 助手聊天 SSE 流的事件载荷：序列化为单行 JSON，未使用字段不输出。
 *
 * <p>{@code type} 取值为 {@code meta}、{@code delta}、{@code done}、{@code error}。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "助手聊天 SSE 流的事件载荷：序列化为单行 JSON，未使用字段不输出")
public record AssistantStreamEvent(
        @Schema(
                        description = "事件类型",
                        allowableValues = {"meta", "delta", "done", "error"})
                String type,
        @Schema(description = "会话标识（字符串形式的 64 位标识），meta 与 done 事件包含") String conversationId,
        @Schema(description = "delta 事件的增量文本") String content,
        @Schema(description = "done 事件落库后的助手消息标识（字符串形式的 64 位标识）") String messageId,
        @Schema(description = "error 事件的五位段位错误码（如 50300）") Integer code,
        @Schema(description = "error 事件的可展示中文提示") String message) {

    public static final String TYPE_META = "meta";
    public static final String TYPE_DELTA = "delta";
    public static final String TYPE_DONE = "done";
    public static final String TYPE_ERROR = "error";

    /** 首帧：告知客户端本次使用的会话标识（64 位标识序列化为字符串）。 */
    public static AssistantStreamEvent meta(String conversationId) {
        return new AssistantStreamEvent(TYPE_META, conversationId, null, null, null, null);
    }

    /** 增量帧：一段模型增量文本。 */
    public static AssistantStreamEvent delta(String content) {
        return new AssistantStreamEvent(TYPE_DELTA, null, content, null, null, null);
    }

    /** 正常终止帧：会话标识与落库的助手消息标识。 */
    public static AssistantStreamEvent done(String conversationId, String messageId) {
        return new AssistantStreamEvent(TYPE_DONE, conversationId, null, messageId, null, null);
    }

    /** 错误终止帧：受控错误码与可展示提示。 */
    public static AssistantStreamEvent error(Integer code, String message) {
        return new AssistantStreamEvent(TYPE_ERROR, null, null, null, code, message);
    }
}
