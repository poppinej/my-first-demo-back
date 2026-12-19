package com.learn.app.support;

import com.learn.app.service.KnowledgeDocument;
import com.learn.app.service.KnowledgeVectorIndex;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 测试用的 {@link KnowledgeVectorIndex} 替身：内存保存已写入文档，记录写入/删除批次与检索入参。
 *
 * <p>同一实例被多个用例共享时，用例开始前应调用 {@link #reset()} 清空记录与行为。
 */
public class FakeKnowledgeVectorIndex implements KnowledgeVectorIndex {

    /** 一次检索调用的入参快照。 */
    public record SearchCall(String query, int topK, double minSimilarity) {}

    private final Map<String, KnowledgeDocument> documents = new LinkedHashMap<>();
    private final List<List<KnowledgeDocument>> upsertBatches = new ArrayList<>();
    private final List<List<String>> deleteBatches = new ArrayList<>();
    private final List<SearchCall> searchCalls = new ArrayList<>();
    private List<String> searchResults = List.of();
    private RuntimeException failure;

    /** 清空已存文档、调用记录与行为，回到初始状态。 */
    public void reset() {
        documents.clear();
        upsertBatches.clear();
        deleteBatches.clear();
        searchCalls.clear();
        searchResults = List.of();
        failure = null;
    }

    /** 预置索引中已有文档（模拟历史索引状态），不记入写入批次。 */
    public void seed(KnowledgeDocument... docs) {
        for (KnowledgeDocument doc : docs) {
            documents.put(doc.id(), doc);
        }
    }

    /** 编排 {@link #search} 的返回值（按相似度降序的文档 id）。 */
    public void respondSearch(String... ids) {
        searchResults = List.of(ids);
    }

    /** 让之后的索引操作以指定异常失败；传 {@code null} 取消。 */
    public void failWith(RuntimeException failure) {
        this.failure = failure;
    }

    @Override
    public void upsert(List<KnowledgeDocument> batch) {
        throwIfFailing();
        List<KnowledgeDocument> copy = List.copyOf(batch);
        upsertBatches.add(copy);
        for (KnowledgeDocument doc : copy) {
            documents.put(doc.id(), doc);
        }
    }

    @Override
    public void delete(List<String> ids) {
        throwIfFailing();
        List<String> copy = List.copyOf(ids);
        deleteBatches.add(copy);
        for (String id : copy) {
            documents.remove(id);
        }
    }

    @Override
    public List<String> search(String query, int topK, double minSimilarity) {
        throwIfFailing();
        searchCalls.add(new SearchCall(query, topK, minSimilarity));
        return searchResults;
    }

    @Override
    public Map<String, String> existingDocuments() {
        throwIfFailing();
        Map<String, String> snapshot = new LinkedHashMap<>();
        documents.forEach((id, doc) -> snapshot.put(id, doc.text()));
        return snapshot;
    }

    /** 当前索引中的全部文档：id → 文档。 */
    public Map<String, KnowledgeDocument> documents() {
        return Map.copyOf(documents);
    }

    /** 每次 {@link #upsert} 的批次快照（按调用顺序）。 */
    public List<List<KnowledgeDocument>> upsertBatches() {
        return List.copyOf(upsertBatches);
    }

    /** 每次 {@link #delete} 的批次快照（按调用顺序）。 */
    public List<List<String>> deleteBatches() {
        return List.copyOf(deleteBatches);
    }

    /** 每次 {@link #search} 的入参（按调用顺序）。 */
    public List<SearchCall> searchCalls() {
        return List.copyOf(searchCalls);
    }

    private void throwIfFailing() {
        if (failure != null) {
            throw failure;
        }
    }
}
