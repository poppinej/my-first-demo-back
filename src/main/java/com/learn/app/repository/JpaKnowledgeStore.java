package com.learn.app.repository;

import com.learn.app.entity.AttractionEntity;
import com.learn.app.entity.AttractionStatus;
import com.learn.app.entity.CityEntity;
import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 知识读取端口的 MySQL 实现。
 *
 * <p>景点走 join 城市的 JPQL（城市已软删除的景点不可见）；帖子分页复用 {@link PostJpaRepository#findPublishedIds}
 * 的公开列表排序（发布时间降序、id 升序）取 id 再回表，按 id 回表走 JPQL 的 IN 查询。
 */
@Repository
public class JpaKnowledgeStore implements KnowledgeStore {

    private final AttractionJpaRepository attractions;
    private final PostJpaRepository posts;

    public JpaKnowledgeStore(AttractionJpaRepository attractions, PostJpaRepository posts) {
        this.attractions = attractions;
        this.posts = posts;
    }

    @Override
    @Transactional(readOnly = true)
    public List<KnowledgeAttraction> loadVisibleAttractions(int offset, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        int safeOffset = Math.max(offset, 0);
        int page = safeOffset / limit;
        int skip = safeOffset % limit;
        List<Object[]> rows =
                attractions.findVisibleForKnowledge(
                        AttractionStatus.PUBLISHED, PageRequest.of(page, limit + skip));
        return rows.stream().skip(skip).map(JpaKnowledgeStore::toAttraction).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<KnowledgeAttraction> loadVisibleAttractionsByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return attractions.findVisibleByIds(AttractionStatus.PUBLISHED, ids).stream()
                .map(JpaKnowledgeStore::toAttraction)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<KnowledgePost> loadPublishedPosts(int offset, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<Long> ids = posts.findPublishedIds(null, limit, Math.max(offset, 0));
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, PostEntity> byId =
                posts.findPublishedByIds(ids, PostStatus.PUBLISHED).stream()
                        .collect(Collectors.toMap(PostEntity::getId, Function.identity()));
        return ids.stream()
                .map(byId::get)
                .filter(Objects::nonNull)
                .map(JpaKnowledgeStore::toPost)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<KnowledgePost> loadPublishedPostsByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return posts.findPublishedByIds(ids, PostStatus.PUBLISHED).stream()
                .map(JpaKnowledgeStore::toPost)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<KnowledgePost> findPublishedPost(long id) {
        return posts.findPublishedByIds(List.of(id), PostStatus.PUBLISHED).stream()
                .findFirst()
                .map(JpaKnowledgeStore::toPost);
    }

    private static KnowledgeAttraction toAttraction(Object[] row) {
        AttractionEntity attraction = (AttractionEntity) row[0];
        CityEntity city = (CityEntity) row[1];
        return new KnowledgeAttraction(
                attraction.getId(),
                attraction.getName(),
                city.getName(),
                attraction.getTopic().code(),
                attraction.getSummary(),
                attraction.getAddress(),
                attraction.getOpeningHours(),
                attraction.getTicketPrice(),
                attraction.getDescription());
    }

    private static KnowledgePost toPost(PostEntity post) {
        return new KnowledgePost(post.getId(), post.getTitle(), post.getContent(), post.getTags());
    }
}
