package com.learn.app.support;

import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import com.learn.app.repository.KnowledgeStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 测试用的 {@link KnowledgeStore} 替身：内存保存可见景点与已发布帖子，分页读取与按 id 回表都在内存完成。
 *
 * <p>同一实例被多个用例共享时，用例开始前应调用 {@link #reset()} 清空数据与调用记录。
 */
public class FakeKnowledgeStore implements KnowledgeStore {

    /** 一次分页读取的入参快照：{@code kind} 为 {@code attraction} 或 {@code post}。 */
    public record PageCall(String kind, int offset, int limit) {}

    private final Map<Long, KnowledgeAttraction> attractions = new LinkedHashMap<>();
    private final Map<Long, KnowledgePost> posts = new LinkedHashMap<>();
    private final List<PageCall> pageCalls = new ArrayList<>();

    /** 清空已存数据与分页调用记录。 */
    public void reset() {
        attractions.clear();
        posts.clear();
        pageCalls.clear();
    }

    /** 预置可见景点（按 id 覆盖）。 */
    public void putAttractions(KnowledgeAttraction... items) {
        for (KnowledgeAttraction item : items) {
            attractions.put(item.id(), item);
        }
    }

    /** 预置已发布帖子（按 id 覆盖）。 */
    public void putPosts(KnowledgePost... items) {
        for (KnowledgePost item : items) {
            posts.put(item.id(), item);
        }
    }

    /** 让指定帖子不再可见（模拟撤回或软删）。 */
    public void removePost(long id) {
        posts.remove(id);
    }

    /** 让指定景点不再可见（模拟下架或软删）。 */
    public void removeAttraction(long id) {
        attractions.remove(id);
    }

    /** 每次分页读取的入参（按调用顺序）。 */
    public List<PageCall> pageCalls() {
        return List.copyOf(pageCalls);
    }

    @Override
    public List<KnowledgeAttraction> loadVisibleAttractions(int offset, int limit) {
        pageCalls.add(new PageCall("attraction", offset, limit));
        return slice(new ArrayList<>(attractions.values()), offset, limit);
    }

    @Override
    public List<KnowledgeAttraction> loadVisibleAttractionsByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream().distinct().map(attractions::get).filter(Objects::nonNull).toList();
    }

    @Override
    public List<KnowledgePost> loadPublishedPosts(int offset, int limit) {
        pageCalls.add(new PageCall("post", offset, limit));
        return slice(new ArrayList<>(posts.values()), offset, limit);
    }

    @Override
    public List<KnowledgePost> loadPublishedPostsByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream().distinct().map(posts::get).filter(Objects::nonNull).toList();
    }

    @Override
    public Optional<KnowledgePost> findPublishedPost(long id) {
        return Optional.ofNullable(posts.get(id));
    }

    private static <T> List<T> slice(List<T> all, int offset, int limit) {
        if (limit <= 0 || offset < 0 || offset >= all.size()) {
            return List.of();
        }
        return List.copyOf(all.subList(offset, Math.min(all.size(), offset + limit)));
    }
}
