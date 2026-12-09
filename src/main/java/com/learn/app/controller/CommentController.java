package com.learn.app.controller;

import com.learn.app.auth.security.AuthCookies;
import com.learn.app.common.ApiResponse;
import com.learn.app.dto.CommentCreateRequest;
import com.learn.app.dto.CommentPageResponse;
import com.learn.app.dto.CommentResponse;
import com.learn.app.service.CommentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评论端点：读公开，写沿用 {@code auth_token} cookie 与既有认证判定链。
 *
 * <p>只做「绑定 + {@code @Valid} + 委派」。参数校验发生在参数解析阶段，必然早于方法体内的鉴权调用， 因此「无凭证且正文为空」得到的是 400 而不是
 * 401（spec「参数校验优先于鉴权」）。
 */
@RestController
@RequestMapping("/api")
@Validated
public class CommentController {

    private final CommentService comments;
    private final ViewerResolver viewers;

    public CommentController(CommentService comments, ViewerResolver viewers) {
        this.comments = comments;
        this.viewers = viewers;
    }

    @PostMapping(value = "/posts/{id}/comments", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<CommentResponse> create(
            @PathVariable long id,
            @Valid @RequestBody CommentCreateRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(comments.create(id, request, viewers.writerId(accessToken)));
    }

    /** 顶层评论分页（最新在前），回复内联；匿名的个人状态不影响评论本身，因此凭证只用于帖子可见性。 */
    @GetMapping("/posts/{id}/comments")
    public ApiResponse<CommentPageResponse> list(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "每页至少 1 条")
                    @Max(value = 100, message = "每页最多 100 条")
                    int size,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(comments.list(id, page, size, viewers.viewer(accessToken)));
    }

    @DeleteMapping("/comments/{commentId}")
    public ApiResponse<Void> delete(
            @PathVariable long commentId,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        comments.delete(commentId, viewers.writerId(accessToken));
        return ApiResponse.ok(null);
    }
}
