package com.learn.app.service;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.PostInteractionResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.entity.VoteType;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 互动聚合层：把投票与收藏两份状态组装成同一形状的快照（design D4）。
 *
 * <p>写端点与读端点共用 {@link #assemble}，所以「投票/收藏响应」与紧随其后的 {@code GET /interactions} 必然逐字一致。
 *
 * <p>可见性一律委托 {@link PostService}：读走 {@code requireReadable}（坏凭证按匿名），写由下游 service 的 {@code
 * requireInteractable} 承担（design D9）。
 */
@Service
public class PostInteractionService {

    private final PostService posts;
    private final VoteService votes;
    private final CollectService collects;

    public PostInteractionService(PostService posts, VoteService votes, CollectService collects) {
        this.posts = posts;
        this.votes = votes;
        this.collects = collects;
    }

    /** 互动快照：已发布帖子对任何人可读，草稿只对作者可读；匿名时个人状态为空。 */
    public PostInteractionResponse snapshot(long postId, Optional<String> subject) {
        posts.requireReadable(postId, subject);
        return assemble(postId, posts.viewerIdOf(subject));
    }

    /** 提交一票并回传完整快照；{@code typeCode} 已在 DTO 层限定取值，这里只做枚举映射与兜底。 */
    public PostInteractionResponse vote(long postId, String typeCode, long voterId) {
        votes.vote(postId, voteType(typeCode), voterId);
        return assemble(postId, voterId);
    }

    /** 提交一次收藏（再次提交即取消）并回传完整快照。 */
    public PostInteractionResponse collect(long postId, long collectorId) {
        collects.collect(postId, collectorId);
        return assemble(postId, collectorId);
    }

    /** 「我的收藏」：只按凭证的账号取，请求里指定他人也不会生效（design D12）。 */
    public PostPageResponse myCollections(long userId, int page, int size) {
        return collects.mine(userId, page, size);
    }

    private PostInteractionResponse assemble(long postId, long viewerId) {
        VoteService.VoteTally voteTally = votes.tally(postId, viewerId);
        CollectService.CollectTally collectTally = collects.tally(postId, viewerId);
        return new PostInteractionResponse(
                voteTally.upCount(),
                voteTally.downCount(),
                collectTally.collectCount(),
                voteTally.userVote() == null ? null : voteTally.userVote().code(),
                collectTally.userCollected());
    }

    private static VoteType voteType(String code) {
        VoteType type = VoteType.fromCode(code);
        if (type == null) {
            throw new BusinessException(ErrorCode.INVALID_PARAM, "投票类型只能是 up 或 down");
        }
        return type;
    }
}
