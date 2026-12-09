package com.learn.app.service;

import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import com.learn.app.repository.PostVoteStore;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 投票业务层：一人一票的切换语义与可见性委托。
 *
 * <p>切换规则：无票 → 创建；与现有票相同 → 取消；与现有票不同 → 改取值。判定放在这里而不是 store， 才能在无数据库的单测里验证（见 {@code
 * VoteServiceTest}）。
 *
 * <p>并发：两个同向请求同时发现"无票"时，第二个会撞唯一键。约定捕获后按"已存在"返回当前统计， <b>不执行第二次切换</b>，否则一次双击会变成"点赞 → 取消"（design D14）。
 */
@Service
public class VoteService {

    private final PostVoteStore votes;
    private final PostService posts;

    public VoteService(PostVoteStore votes, PostService posts) {
        this.votes = votes;
        this.posts = posts;
    }

    /** 提交一票并返回该帖子的投票统计与调用方当前票。 */
    public VoteTally vote(long postId, VoteType incoming, long voterId) {
        posts.requireInteractable(postId, voterId);

        Optional<PostVoteEntity> existing = votes.find(postId, voterId);
        if (existing.isEmpty()) {
            insertUnlessRaced(postId, voterId, incoming);
        } else if (existing.get().getVoteType() == incoming) {
            votes.delete(postId, voterId);
        } else {
            votes.changeType(existing.get(), incoming);
        }
        return tally(postId, voterId);
    }

    /** 读取统计与个人状态：匿名传 {@code 0}（不是合法雪花标识），查不到票即 {@code userVote} 为 {@code null}， 不需要额外的匿名分支。 */
    public VoteTally tally(long postId, long viewerId) {
        VoteType userVote =
                votes.find(postId, viewerId).map(PostVoteEntity::getVoteType).orElse(null);
        return new VoteTally(
                votes.count(postId, VoteType.UP), votes.count(postId, VoteType.DOWN), userVote);
    }

    /** 撞唯一键说明另一个并发请求已经写入；不重试、不翻转，直接按已存在返回。 */
    private void insertUnlessRaced(long postId, long voterId, VoteType type) {
        PostVoteEntity vote = new PostVoteEntity();
        vote.setPostId(postId);
        vote.setUserId(voterId);
        vote.setVoteType(type);
        try {
            votes.insert(vote);
        } catch (DataIntegrityViolationException raced) {
            // 约定行为，不是错误：并发下由先到者决定那一票，本次请求只回报当前状态（design D14）。
        }
    }

    /** 投票统计快照：计数与当前票，供互动聚合端点与写端点共用。 */
    public record VoteTally(long upCount, long downCount, VoteType userVote) {}
}
