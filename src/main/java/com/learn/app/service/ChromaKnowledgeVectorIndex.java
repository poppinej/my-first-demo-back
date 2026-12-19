package com.learn.app.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.ai.chroma.vectorstore.ChromaApi;
import org.springframework.ai.chroma.vectorstore.ChromaVectorStore;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.TokenCountBatchingStrategy;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.chroma.autoconfigure.ChromaVectorStoreProperties;

/**
 * Chroma 向量索引适配器：屏蔽 Chroma API 与 {@link ChromaVectorStore} 细节，向索引同步与检索提供 {@link
 * KnowledgeVectorIndex} 端口。
 *
 * <p>不使用 Spring AI 的 Chroma 自动配置，首次使用时才同步初始化：优先 {@code createCollection}（显式 {@code
 * hnsw:space=cosine}），失败再用 {@code getCollection} 确认集合已存在；确认后构建 {@link ChromaVectorStore} 并手动 {@code
 * afterPropertiesSet()}。初始化成功缓存实例，失败不缓存、下次调用重试。Chroma API v2 的集合路径参数只接受 UUID， 分页读取须用创建/查询返回的集合
 * id，而不是集合名。
 */
public class ChromaKnowledgeVectorIndex implements KnowledgeVectorIndex {

    private static final int PAGE_SIZE = 200;
    private static final String COLLECTION_SPACE_KEY = "hnsw:space";
    private static final String COSINE_SPACE = "cosine";

    private final ChromaApi chromaApi;
    private final String tenantName;
    private final String databaseName;
    private final String collectionName;
    private final EmbeddingModel embeddingModel;
    private final VectorStore presetVectorStore;
    private final Object initLock = new Object();
    private volatile VectorStore vectorStore;
    private volatile String collectionId;

    /** 生产构造器：懒初始化时构建真实 {@link ChromaVectorStore}（需要 {@link EmbeddingModel}）。 */
    public ChromaKnowledgeVectorIndex(
            ChromaApi chromaApi,
            ChromaVectorStoreProperties properties,
            EmbeddingModel embeddingModel) {
        this.chromaApi = chromaApi;
        this.tenantName = properties.getTenantName();
        this.databaseName = properties.getDatabaseName();
        this.collectionName = properties.getCollectionName();
        this.embeddingModel = embeddingModel;
        this.presetVectorStore = null;
    }

    /** 测试构造器：直接注入替身 {@link VectorStore}，跳过 {@link ChromaVectorStore} 构建；集合确认逻辑仍照常执行。 */
    ChromaKnowledgeVectorIndex(
            ChromaApi chromaApi,
            VectorStore vectorStore,
            String tenantName,
            String databaseName,
            String collectionName) {
        this.chromaApi = chromaApi;
        this.tenantName = tenantName;
        this.databaseName = databaseName;
        this.collectionName = collectionName;
        this.embeddingModel = null;
        this.presetVectorStore = vectorStore;
    }

    @Override
    public void upsert(List<KnowledgeDocument> documents) {
        if (documents == null || documents.isEmpty()) {
            return;
        }
        List<Document> batch =
                documents.stream().map(ChromaKnowledgeVectorIndex::toDocument).toList();
        vectorStore().add(batch);
    }

    @Override
    public void delete(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        vectorStore().delete(ids);
    }

    @Override
    public List<String> search(String query, int topK, double minSimilarity) {
        SearchRequest request =
                SearchRequest.builder()
                        .query(query)
                        .topK(topK)
                        .similarityThreshold(minSimilarity)
                        .build();
        List<Document> hits = vectorStore().similaritySearch(request);
        if (hits == null) {
            return List.of();
        }
        return hits.stream().map(Document::getId).toList();
    }

    @Override
    public Map<String, String> existingDocuments() {
        vectorStore();
        Map<String, String> result = new LinkedHashMap<>();
        int offset = 0;
        while (true) {
            ChromaApi.GetEmbeddingsRequest request =
                    new ChromaApi.GetEmbeddingsRequest(
                            null,
                            null,
                            PAGE_SIZE,
                            offset,
                            List.of(ChromaApi.QueryRequest.Include.DOCUMENTS));
            ChromaApi.GetEmbeddingResponse response =
                    chromaApi.getEmbeddings(tenantName, databaseName, collectionId, request);
            List<String> ids =
                    response == null || response.ids() == null ? List.of() : response.ids();
            List<String> documents =
                    response == null || response.documents() == null
                            ? List.of()
                            : response.documents();
            for (int i = 0; i < ids.size(); i++) {
                String text =
                        i < documents.size() && documents.get(i) != null ? documents.get(i) : "";
                result.put(ids.get(i), text);
            }
            if (ids.size() < PAGE_SIZE) {
                break;
            }
            offset += PAGE_SIZE;
        }
        return result;
    }

    private VectorStore vectorStore() {
        VectorStore ready = this.vectorStore;
        if (ready != null) {
            return ready;
        }
        synchronized (initLock) {
            if (this.vectorStore != null) {
                return this.vectorStore;
            }
            String resolvedCollectionId = ensureCollection();
            VectorStore initialized =
                    presetVectorStore != null ? presetVectorStore : buildChromaVectorStore();
            this.collectionId = resolvedCollectionId;
            this.vectorStore = initialized;
            return initialized;
        }
    }

    private String ensureCollection() {
        try {
            return requireCollectionId(
                    chromaApi.createCollection(
                            tenantName,
                            databaseName,
                            new ChromaApi.CreateCollectionRequest(
                                    collectionName, Map.of(COLLECTION_SPACE_KEY, COSINE_SPACE))));
        } catch (RuntimeException createFailure) {
            try {
                return requireCollectionId(
                        chromaApi.getCollection(tenantName, databaseName, collectionName));
            } catch (RuntimeException getFailure) {
                getFailure.addSuppressed(createFailure);
                throw getFailure;
            }
        }
    }

    private static String requireCollectionId(ChromaApi.Collection collection) {
        if (collection == null || collection.id() == null || collection.id().isBlank()) {
            throw new IllegalStateException("Chroma 集合缺少 id");
        }
        return collection.id();
    }

    private VectorStore buildChromaVectorStore() {
        ChromaVectorStore store =
                ChromaVectorStore.builder(chromaApi, embeddingModel)
                        .tenantName(tenantName)
                        .databaseName(databaseName)
                        .collectionName(collectionName)
                        .initializeSchema(false)
                        .batchingStrategy(new TokenCountBatchingStrategy())
                        .build();
        try {
            store.afterPropertiesSet();
        } catch (Exception ex) {
            throw new IllegalStateException("Chroma 向量库初始化失败", ex);
        }
        return store;
    }

    private static Document toDocument(KnowledgeDocument document) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceType", document.sourceType());
        metadata.put("sourceId", document.sourceId());
        metadata.put("chunkIndex", chunkIndex(document.id()));
        return Document.builder()
                .id(document.id())
                .text(document.text())
                .metadata(metadata)
                .build();
    }

    private static String chunkIndex(String id) {
        int separator = id.lastIndexOf('#');
        if (separator < 0 || separator == id.length() - 1) {
            throw new IllegalArgumentException("知识文档 id 缺少块序号: " + id);
        }
        return id.substring(separator + 1);
    }
}
