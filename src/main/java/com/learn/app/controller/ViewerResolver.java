package com.learn.app.controller;

import com.learn.app.auth.service.AuthService;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 从 {@code auth_token} cookie 解析调用方标识，供所有端点共用一份口径。
 *
 * <p>两种用法对应两套失败语义：写端点用 {@link #subject}，未登录 / 锁定 / 不可用按既有认证链抛 {@link BusinessException}（401 / 423 /
 * 403）；读端点用 {@link #viewer}，坏凭证一律按匿名处理， 公开内容不因此不可读。
 *
 * <p>抽出来的原因：投票、收藏、评论三类端点与帖子端点共用同一套凭证判定，各写一份就会在某一处漏掉宽容处理。
 */
@Component
public class ViewerResolver {

    private final AuthService auth;

    public ViewerResolver(AuthService auth) {
        this.auth = auth;
    }

    /** 写端点的调用方标识：401 / 403 / 423 全部由这条既有链产生。 */
    public String subject(String accessToken) {
        return auth.currentUser(accessToken).id();
    }

    /**
     * 写端点的数值标识。
     *
     * <p>{@code sub} 不是十进制时按未认证处理：能签名却不能解析的凭证说明签发侧有误，不应被当成合法账号。
     */
    public long writerId(String accessToken) {
        try {
            return Long.parseLong(subject(accessToken));
        } catch (NumberFormatException malformed) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
    }

    /** 读端点宽容凭证：坏 token、未验证、锁定账号都按匿名处理，公开内容不因此不可读。 */
    public Optional<String> viewer(String accessToken) {
        try {
            return Optional.of(subject(accessToken));
        } catch (BusinessException ignored) {
            return Optional.empty();
        }
    }
}
