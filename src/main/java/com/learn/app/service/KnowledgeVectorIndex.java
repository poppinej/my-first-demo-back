package com.learn.app.service;

import java.util.List;
import java.util.Map;

/**
 * 知识向量索引端口：屏蔽具体向量库实现，供索引同步与检索使用。
 *
 * <p>写入按 {@link KnowledgeDocument#id()} 覆盖既有文档；检索只返回文档 id，由调用方回表校验可见性并取最新正文。
 */
public interface KnowledgeVectorIndex {

    /** 新增或覆盖写入文档（调用方保证单次 ≤ 10 条，匹配 Embedding 单批上限）。 */
    void upsert(List<KnowledgeDocument> documents);

    /** 按文档 id 删除。 */
    void delete(List<String> ids);

    /** 相似度检索：返回按相似度降序排列的文档 id，过滤低于 {@code minSimilarity} 的命中。 */
    List<String> search(String query, int topK, double minSimilarity);

    /** 读取索引中的全部文档：id → 已有正文。 */
    Map<String, String> existingDocuments();
}
