package com.learn.app.controller;

import com.learn.app.auth.security.AuthCookies;
import com.learn.app.common.ApiResponse;
import com.learn.app.dto.AssistantChatRequest;
import com.learn.app.dto.AssistantConversationResponse;
import com.learn.app.dto.AssistantStreamEvent;
import com.learn.app.service.AssistantChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 助手端点：流式聊天与最近会话恢复。
 *
 * <p>只做「绑定 + {@code @Valid} + 委派」：聊天端点在请求线程内同步调用 {@link
 * AssistantChatService#prepareTurn}（校验、归属、落库用户消息与 组装窗口），建流前的任何 {@code BusinessException}
 * 都交由全局异常出口形成统一 JSON 信封；通过后才创建 {@link SseEmitter} 并启动流。
 *
 * <p>聊天映射刻意不声明 {@code produces = text/event-stream}：一旦声明，MVC 写入的可产出媒体类型会让建流前的 JSON 错误信封内容协商成
 * 406。改为返回 {@code ResponseEntity<SseEmitter>} 并在响应头显式设置 {@code Content-Type} 与 {@code
 * Cache-Control}。
 */
@RestController
@RequestMapping("/api/assistant")
@Validated
public class AssistantController {

    private final AssistantChatService assistant;
    private final ViewerResolver viewers;

    public AssistantController(AssistantChatService assistant, ViewerResolver viewers) {
        this.assistant = assistant;
        this.viewers = viewers;
    }

    @PostMapping(value = "/chat", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "发送助手消息（SSE 流式）",
            description =
                    "请求体为 application/json。建流前的鉴权、校验、媒体类型与归属错误返回统一 JSON 错误信封；建流成功后返回"
                            + " text/event-stream，每帧 data 为 AssistantStreamEvent 的 JSON：meta → delta → done，异常或空输出时以"
                            + " error 终止。")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            description = "SSE 事件流：meta → delta → done，或异常/空输出时以 error 终止",
            content =
                    @Content(
                            mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                            schema = @Schema(implementation = AssistantStreamEvent.class)))
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "400",
            description = "参数校验失败，data.fields 指出非法字段",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "401",
            description = "未登录或凭证失效（40100）",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "404",
            description = "会话不存在或不属于当前用户（40400）",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "415",
            description = "请求体不是 application/json（41500）",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    public ResponseEntity<SseEmitter> chat(
            @Valid @RequestBody AssistantChatRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        AssistantChatService.PreparedTurn prepared =
                assistant.prepareTurn(
                        viewers.writerId(accessToken), request.conversationId(), request.content());
        SseEmitter emitter = new SseEmitter(AssistantChatService.STREAM_TIMEOUT_MS);
        assistant.stream(prepared, emitter);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .cacheControl(CacheControl.noCache())
                .body(emitter);
    }

    @GetMapping("/conversations/latest")
    @Operation(
            summary = "读取最近会话",
            description = "返回调用方最近活跃的未删除会话及其最近 50 条消息（时间正序）；无会话时 data 为 null。")
    public ApiResponse<AssistantConversationResponse> latest(
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(assistant.getLatestConversation(viewers.writerId(accessToken)));
    }
}
