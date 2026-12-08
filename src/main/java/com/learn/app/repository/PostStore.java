package com.learn.app.repository;

import com.learn.app.entity.PostEntity;
import java.time.Instant;
import java.util.Optional;
import org.springframework.lang.Nullable;

/**
 * 帖子持久化接口。
 *
 * <p>签名按「可翻译成一条 SQL」设计（见 design D4）：筛选、排序、分页与计数都在实现里完成，不在 service 里对全表做 stream 过滤——这样 MySQL
 * 迁移时只换实现，接口与调用方不动。
 *
 * <p>标识与 {@code createdAt} / {@code updatedAt} 由实现负责写入，service 不得生成。
 */
public interface PostStore {

    /** 插入并回填 {@code id}、{@code createdAt}、{@code updatedAt}。 */
    PostEntity insert(PostEntity post);

    /** 按标识读取可读帖子：已软删除的视为不存在。 */
    Optional<PostEntity> findReadable(long id);

    /** 按标识读取，包含已软删除的帖子；仅供删除等内部判定使用。 */
    Optional<PostEntity> findByIdIncludingDeleted(long id);

    /** 更新并推进 {@code updatedAt}。 */
    PostEntity update(PostEntity post);

    /** 软删除；已删除或不存在时返回 {@code false}，保证幂等。 */
    boolean markDeleted(long id, Instant deletedAt);

    /** 公开列表：只含已发布且未删除的帖子，{@code tag} 为 {@code null} 表示不筛选。 */
    PostPageResult findPublished(int page, int size, @Nullable String tag);
}
