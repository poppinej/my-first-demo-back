package com.learn.app.controller;

import com.learn.app.auth.security.AuthCookies;
import com.learn.app.auth.service.AuthService;
import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.dto.PostDetailResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.dto.PostUpdateRequest;
import com.learn.app.service.PostService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 帖子端点：读公开，写沿用 {@code auth_token} cookie 与既有认证判定链（design D5 / D14）。
 *
 * <p>只做「绑定 + {@code @Valid} + 委派」：业务失败抛 {@link BusinessException}，由全局出口统一成形。
 * 参数校验发生在参数解析阶段，必然早于方法体内的鉴权调用（spec「参数校验优先于鉴权」）。
 */
@RestController
@RequestMapping("/api/posts")
@Validated
public class PostController {

    /** 与标签字段约束一致的小写 kebab-case。 */
    private static final String TAG_PATTERN = "[a-z0-9]+(-[a-z0-9]+)*";

    private final PostService posts;
    private final AuthService auth;

    public PostController(PostService posts, AuthService auth) {
        this.posts = posts;
        this.auth = auth;
    }

    @GetMapping
    public ApiResponse<PostPageResponse> list(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "每页至少 1 条")
                    @Max(value = 50, message = "每页最多 50 条")
                    int size,
            @RequestParam(required = false)
                    @Pattern(regexp = TAG_PATTERN, message = "标签必须是小写 kebab-case")
                    String tag) {
        return ApiResponse.ok(posts.list(page, size, tag));
    }

    @GetMapping("/{id}")
    public ApiResponse<PostDetailResponse> detail(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(posts.read(id, viewer(accessToken)));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<PostDetailResponse> create(
            @Valid @RequestBody PostCreateRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(posts.create(request, subject(accessToken)));
    }

    @PatchMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<PostDetailResponse> update(
            @PathVariable long id,
            @Valid @RequestBody PostUpdateRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(posts.update(id, request, subject(accessToken)));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        posts.delete(id, subject(accessToken));
        return ApiResponse.ok(null);
    }

    /** 写端点的调用方标识：401 / 403 / 423 全部由这条既有链产生。 */
    private String subject(String accessToken) {
        return auth.currentUser(accessToken).id();
    }

    /** 读端点宽容凭证：坏 token、未验证、锁定账号都按匿名处理，公开内容不因此不可读。 */
    private Optional<String> viewer(String accessToken) {
        try {
            return Optional.of(subject(accessToken));
        } catch (BusinessException ignored) {
            return Optional.empty();
        }
    }
}
