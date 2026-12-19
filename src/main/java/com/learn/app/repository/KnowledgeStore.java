package com.learn.app.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 知识库的公开内容读取端口：只暴露可进入索引与检索的可见行（已发布景点 + 已发布帖子）。
 *
 * <p>可见性过滤写在实现查询里，不提供任何能看到草稿或已软删除行的读取方法，从查询面收敛知识范围。
 */
public interface KnowledgeStore {

    /** 分页读取可见景点（评分降序、id 升序）。 */
    List<KnowledgeAttraction> loadVisibleAttractions(int offset, int limit);

    /** 按 id 回表可见景点；空集合直接返回空，不可见或不存在的 id 不返回。 */
    List<KnowledgeAttraction> loadVisibleAttractionsByIds(Collection<Long> ids);

    /** 分页读取已发布帖子（发布时间降序、id 升序）。 */
    List<KnowledgePost> loadPublishedPosts(int offset, int limit);

    /** 按 id 回表已发布帖子；空集合直接返回空，不可见或不存在的 id 不返回。 */
    List<KnowledgePost> loadPublishedPostsByIds(Collection<Long> ids);

    /** 按 id 读单条已发布帖子；不可见与不存在同形为空。 */
    Optional<KnowledgePost> findPublishedPost(long id);
}
