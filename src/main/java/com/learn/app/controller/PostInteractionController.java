package com.learn.app.controller;

import com.learn.app.auth.security.AuthCookies;
import com.learn.app.common.ApiResponse;
import com.learn.app.dto.PostInteractionResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.dto.VoteRequest;
import com.learn.app.service.PostInteractionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 互动端点：快照读取、投票与收藏 toggle、我的收藏。
 *
 * <p>只做「绑定 + {@code @Valid} + 委派」。读端点用 {@link ViewerResolver#viewer} 的宽容凭证；写端点用 {@link
 * ViewerResolver#writerId}，401 / 403 / 423 全部由既有认证链产生。
 *
 * <p>{@code GET /api/me/collections} 只认凭证：请求里带任何账号标识参数都被忽略（design D12），所以方法签名刻意不声明 {@code userId}
 * 参数。
 */
@RestController
@RequestMapping("/api")
@Validated
public class PostInteractionController {

    private final PostInteractionService interactions;
    private final ViewerResolver viewers;

    public PostInteractionController(PostInteractionService interactions, ViewerResolver viewers) {
        this.interactions = interactions;
        this.viewers = viewers;
    }

    @GetMapping("/posts/{id}/interactions")
    public ApiResponse<PostInteractionResponse> snapshot(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(interactions.snapshot(id, viewers.viewer(accessToken)));
    }

    @PostMapping(value = "/posts/{id}/vote", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<PostInteractionResponse> vote(
            @PathVariable long id,
            @Valid @RequestBody VoteRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(interactions.vote(id, request.type(), viewers.writerId(accessToken)));
    }

    @PostMapping("/posts/{id}/collect")
    public ApiResponse<PostInteractionResponse> collect(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(interactions.collect(id, viewers.writerId(accessToken)));
    }

    @GetMapping("/me/collections")
    public ApiResponse<PostPageResponse> myCollections(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "每页至少 1 条")
                    @Max(value = 100, message = "每页最多 100 条")
                    int size,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(
                interactions.myCollections(viewers.writerId(accessToken), page, size));
    }
}
