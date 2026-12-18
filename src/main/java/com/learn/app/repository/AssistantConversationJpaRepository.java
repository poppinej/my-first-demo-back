package com.learn.app.repository;

import com.learn.app.entity.AssistantConversationEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 会话表的 Spring Data 入口，只由 {@link JpaAssistantStore} 使用。 */
public interface AssistantConversationJpaRepository
        extends JpaRepository<AssistantConversationEntity, Long> {

    @Query(
            "SELECT c FROM AssistantConversationEntity c"
                    + " WHERE c.id = :id AND c.userId = :userId AND c.deletedAt IS NULL")
    Optional<AssistantConversationEntity> findOwned(
            @Param("id") long id, @Param("userId") long userId);

    @Query(
            "SELECT c FROM AssistantConversationEntity c"
                    + " WHERE c.userId = :userId AND c.deletedAt IS NULL"
                    + " ORDER BY c.lastMessageAt DESC, c.id DESC")
    List<AssistantConversationEntity> findLatest(@Param("userId") long userId, Pageable pageable);

    /** 最近活跃时刻：直接 UPDATE，不带乐观锁条件，避免异步回调因版本过期失败。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "UPDATE AssistantConversationEntity c SET c.lastMessageAt = :lastMessageAt"
                    + " WHERE c.id = :id AND c.userId = :userId AND c.deletedAt IS NULL")
    int touch(
            @Param("id") long id,
            @Param("userId") long userId,
            @Param("lastMessageAt") Instant lastMessageAt);
}
