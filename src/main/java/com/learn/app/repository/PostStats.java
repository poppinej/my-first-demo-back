package com.learn.app.repository;

/**
 * 一篇帖子的三项互动计数。
 *
 * <p>口径与 {@code PostInteractionResponse} 的 {@code upCount} / {@code collectCount} 一致：投票取消即删行，
 * 收藏取消同理，评论只数未软删除的行（design D1 / D2）。
 */
public record PostStats(long commentCount, long upCount, long collectCount) {

    /** 无任何互动时的取值，用于批量统计里未命中的标识。 */
    public static final PostStats ZERO = new PostStats(0, 0, 0);
}
