package com.learn.app.support;

import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import com.learn.app.repository.PostVoteStore;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 测试用的进程内 {@link PostVoteStore}：只服务 service 层单测，不参与生产装配。
 *
 * <p>它刻意复刻真库的两条硬性质：同一 {@code (postId, userId)} 只有一条记录，重复插入抛 {@link
 * DataIntegrityViolationException}。否则 D14「撞唯一键按已存在处理」在单测里无从验证。
 */
public class FakeVoteStore implements PostVoteStore {

    private final Map<String, PostVoteEntity> votes = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong();
    private final Clock clock;

    /** 置为 true 时，下一次 {@link #insert} 会先落行再抛冲突，模拟并发下另一个线程已抢先提交。 */
    private boolean conflictOnNextInsert;

    public FakeVoteStore(Clock clock) {
        this.clock = clock;
    }

    /** 让下一次插入表现得像并发输家：数据已存在，本次插入撞唯一键。 */
    public void conflictOnNextInsert() {
        this.conflictOnNextInsert = true;
    }

    @Override
    public Optional<PostVoteEntity> find(long postId, long userId) {
        return Optional.ofNullable(votes.get(key(postId, userId)));
    }

    @Override
    public void insert(PostVoteEntity vote) {
        Instant now = clock.instant();
        vote.setId(idSequence.incrementAndGet());
        vote.setCreatedAt(now);
        vote.setUpdatedAt(now);
        vote.setVersion(0);

        boolean conflict = conflictOnNextInsert;
        conflictOnNextInsert = false;
        PostVoteEntity previous = votes.putIfAbsent(key(vote.getPostId(), vote.getUserId()), vote);
        if (conflict || previous != null) {
            throw new DataIntegrityViolationException("Duplicate entry for post_votes");
        }
    }

    @Override
    public void changeType(PostVoteEntity vote, VoteType type) {
        vote.setVoteType(type);
        vote.setUpdatedAt(clock.instant());
        vote.setVersion(vote.getVersion() + 1);
        votes.put(key(vote.getPostId(), vote.getUserId()), vote);
    }

    @Override
    public boolean delete(long postId, long userId) {
        return votes.remove(key(postId, userId)) != null;
    }

    @Override
    public long count(long postId, VoteType type) {
        return votes.values().stream()
                .filter(vote -> vote.getPostId() == postId && vote.getVoteType() == type)
                .count();
    }

    private static String key(long postId, long userId) {
        return postId + ":" + userId;
    }
}
