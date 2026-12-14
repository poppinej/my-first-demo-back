package com.learn.app.service;

import com.learn.app.entity.NotificationType;
import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import com.learn.app.repository.PostVoteStore;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 投票业务层：一人一票的切换语义与可见性委托。
 *
 * <p>切换规则：无票 → 创建；与现有票相同 → 取消；与现有票不同 → 改取值。判定放在这里而不是 store， 才能在无数据库的单测里验证（见 {@code
 * VoteServiceTest}）。
 *
 * <p>并发：两个同向请求同时发现"无票"时，第二个会撞唯一键。约定捕获后按"已存在"返回当前统计， <b>不执行第二次切换</b>，否则一次双击会变成"点赞 → 取消"（design D14）。
 *
 * <p>通知：只有点赞（{@code up}）才是事件源——通知文案是「赞了你的攻略」，反对票不产生通知。通知写入失败只记 WARN，不改变投票本身的返回（design 3.2）。
 */
@Service
public class VoteService {

    private static final Logger log = LoggerFactory.getLogger(VoteService.class);

    private final PostVoteStore votes;
    private final PostService posts;
    private final NotificationService notifications;

    public VoteService(PostVoteStore votes, PostService posts, NotificationService notifications) {
        this.votes = votes;
        this.posts = posts;
        this.notifications = notifications;
    }

    /** 提交一票并返回该帖子的投票统计与调用方当前票。 */
    public VoteTally vote(long postId, VoteType incoming, long voterId) {
        PostEntity post = posts.requireInteractable(postId, voterId);

        Optional<PostVoteEntity> existing = votes.find(postId, voterId);
        if (existing.isEmpty()) {
            if (insertUnlessRaced(postId, voterId, incoming)) {
                recordLike(post, voterId, incoming);
            }
        } else if (existing.get().getVoteType() == incoming) {
            votes.delete(postId, voterId);
            revokeLike(post, voterId, existing.get().getVoteType());
        } else {
            // changeType 会就地改写实体上的票型，撤销必须用改动前的值。
            VoteType previous = existing.get().getVoteType();
            votes.changeType(existing.get(), incoming);
            revokeLike(post, voterId, previous);
            recordLike(post, voterId, incoming);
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

    /**
     * 撞唯一键说明另一个并发请求已经写入；不重试、不翻转，直接按已存在返回。
     *
     * @return 本次是否真的插入了新票；并发输家为 {@code false}，不应再写通知
     */
    private boolean insertUnlessRaced(long postId, long voterId, VoteType type) {
        PostVoteEntity vote = new PostVoteEntity();
        vote.setPostId(postId);
        vote.setUserId(voterId);
        vote.setVoteType(type);
        try {
            votes.insert(vote);
            return true;
        } catch (DataIntegrityViolationException raced) {
            // 约定行为，不是错误：并发下由先到者决定那一票，本次请求只回报当前状态（design D14）。
            return false;
        }
    }

    /** 点赞才写通知：接收人是帖子作者，操作者是投票者。 */
    private void recordLike(PostEntity post, long voterId, VoteType type) {
        if (type != VoteType.UP) {
            return;
        }
        try {
            notifications.record(
                    NotificationType.POST_VOTE,
                    post.getAuthorId(),
                    voterId,
                    post.getId(),
                    post.getTitle(),
                    null);
        } catch (RuntimeException failure) {
            log.warn("点赞通知写入失败，主操作照常返回：postId={}, voterId={}", post.getId(), voterId, failure);
        }
    }

    /** 取消的若是点赞，对应通知一并撤销。 */
    private void revokeLike(PostEntity post, long voterId, VoteType removed) {
        if (removed != VoteType.UP) {
            return;
        }
        try {
            notifications.revoke(
                    post.getAuthorId(), voterId, NotificationType.POST_VOTE, post.getId());
        } catch (RuntimeException failure) {
            log.warn("点赞通知撤销失败，主操作照常返回：postId={}, voterId={}", post.getId(), voterId, failure);
        }
    }

    /** 投票统计快照：计数与当前票，供互动聚合端点与写端点共用。 */
    public record VoteTally(long upCount, long downCount, VoteType userVote) {}
}
