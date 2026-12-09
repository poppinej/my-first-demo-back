package com.learn.app.repository;

import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 投票的 MySQL 实现：标识与审计时间的写入口只在这里。
 *
 * <p>{@code id} 由 {@link SnowflakeIdGenerator} 生成（不用 {@code AUTO_INCREMENT}），{@code createdAt} /
 * {@code updatedAt} 由数据库默认值与 {@code ON UPDATE} 写入，实体侧只回读。
 */
@Repository
public class JpaPostVoteStore implements PostVoteStore {

    private final PostVoteJpaRepository votes;
    private final SnowflakeIdGenerator idGenerator;

    public JpaPostVoteStore(PostVoteJpaRepository votes, SnowflakeIdGenerator idGenerator) {
        this.votes = votes;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PostVoteEntity> find(long postId, long userId) {
        return votes.findActive(postId, userId);
    }

    @Override
    @Transactional
    public void insert(PostVoteEntity vote) {
        vote.setId(idGenerator.nextId());
        vote.setDeletedAt(null);
        vote.setVersion(0);
        votes.saveAndFlush(vote);
    }

    @Override
    @Transactional
    public void changeType(PostVoteEntity vote, VoteType type) {
        vote.setVoteType(type);
        votes.saveAndFlush(vote);
    }

    @Override
    @Transactional
    public boolean delete(long postId, long userId) {
        return votes.deleteByOwner(postId, userId) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(long postId, VoteType type) {
        return votes.countActive(postId, type);
    }
}
