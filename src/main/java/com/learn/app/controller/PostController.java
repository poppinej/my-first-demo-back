package com.learn.app.controller;

import com.learn.app.auth.security.AuthCookies;
import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.dto.PostDetailResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.dto.PostUpdateRequest;
import com.learn.app.repository.PostSort;
import com.learn.app.service.PostService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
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

    /** 排序取值：最新发布、最多点赞、最多评论（design D5）。 */
    private static final String SORT_PATTERN = "latest|upvotes|comments";

    private final PostService posts;
    private final ViewerResolver viewers;

    public PostController(PostService posts, ViewerResolver viewers) {
        this.posts = posts;
        this.viewers = viewers;
    }

    @GetMapping
    public ApiResponse<PostPageResponse> list(
            @RequestParam(required = false) @Min(value = 1, message = "页码从 1 开始") Integer page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "每页至少 1 条")
                    @Max(value = 100, message = "每页最多 100 条")
                    int size,
            @RequestParam(required = false)
                    @Pattern(regexp = TAG_PATTERN, message = "标签必须是小写 kebab-case")
                    String tag,
            @RequestParam(defaultValue = "latest")
                    @Pattern(regexp = SORT_PATTERN, message = "排序只能是 latest、upvotes 或 comments")
                    String sort,
            @RequestParam(required = false) String cursor) {
        // 跨参数规则只能写在方法体首行：单参数形状由上面的 @Pattern / @Min / @Max 拦住（design D8）
        requireCursorCombination(page, sort, cursor);
        return ApiResponse.ok(posts.list(page == null ? 1 : page, size, tag, sort, cursor));
    }

    /** 游标与页码、与计数排序都互斥：同时出现时明确指向 {@code cursor} 字段，而不是悄悄忽略其一。 */
    private static void requireCursorCombination(Integer page, String sort, String cursor) {
        if (cursor == null) {
            return;
        }
        if (page != null) {
            throw cursorRejected("游标与页码不能同时使用，请只用其中一种翻页方式");
        }
        if (!PostSort.LATEST.code().equals(sort)) {
            throw cursorRejected("游标只能与 sort=latest 组合");
        }
    }

    private static BusinessException cursorRejected(String message) {
        return new BusinessException(
                ErrorCode.INVALID_PARAM,
                message,
                new FieldViolationPayload(List.of(new FieldViolation("cursor", message))));
    }

    @GetMapping("/{id}")
    public ApiResponse<PostDetailResponse> detail(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(posts.read(id, viewers.viewer(accessToken)));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<PostDetailResponse> create(
            @Valid @RequestBody PostCreateRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(posts.create(request, viewers.subject(accessToken)));
    }

    @PatchMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<PostDetailResponse> update(
            @PathVariable long id,
            @Valid @RequestBody PostUpdateRequest request,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(posts.update(id, request, viewers.subject(accessToken)));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        posts.delete(id, viewers.subject(accessToken));
        return ApiResponse.ok(null);
    }
}
