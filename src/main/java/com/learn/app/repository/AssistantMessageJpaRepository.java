package com.learn.app.repository;

import com.learn.app.entity.AssistantMessageEntity;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 消息表的 Spring Data 入口，只由 {@link JpaAssistantStore} 使用。 */
public interface AssistantMessageJpaRepository extends JpaRepository<AssistantMessageEntity, Long> {

    @Query(
            "SELECT m FROM AssistantMessageEntity m"
                    + " WHERE m.conversationId = :conversationId AND m.deletedAt IS NULL"
                    + " ORDER BY m.createdAt DESC, m.id DESC")
    List<AssistantMessageEntity> findRecent(
            @Param("conversationId") long conversationId, Pageable pageable);
}
