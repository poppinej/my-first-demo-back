package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chroma.vectorstore.ChromaApi;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

/** 验收 Chroma 向量索引适配器：懒初始化集合、upsert 映射、delete/search 委托与 existingDocuments 分页。 */
class ChromaKnowledgeVectorIndexTest {

    private static final String TENANT = "default_tenant";
    private static final String DATABASE = "default_database";
    private static final String COLLECTION = "wanderchina_knowledge";
    private static final String COLLECTION_ID = "c1f0a7d2-0000-4000-8000-000000000001";

    private final ChromaApi chromaApi = mock(ChromaApi.class);
    private final VectorStore vectorStore = mock(VectorStore.class);
    private final ChromaKnowledgeVectorIndex index =
            new ChromaKnowledgeVectorIndex(chromaApi, vectorStore, TENANT, DATABASE, COLLECTION);

    @BeforeEach
    void stubCollectionCreation() {
        when(chromaApi.createCollection(
                        eq(TENANT), eq(DATABASE), any(ChromaApi.CreateCollectionRequest.class)))
                .thenReturn(new ChromaApi.Collection(COLLECTION_ID, COLLECTION, Map.of()));
    }

    @Test
    @DisplayName("首次使用：createCollection 带集合名与 hnsw:space=cosine，成功后缓存实例只初始化一次")
    void initializesCollectionWithCosineSpaceOnFirstUse() {
        index.upsert(List.of(new KnowledgeDocument("post:1#0", "post", "1", "正文")));
        index.upsert(List.of(new KnowledgeDocument("post:2#0", "post", "2", "正文")));

        ArgumentCaptor<ChromaApi.CreateCollectionRequest> captor =
                ArgumentCaptor.forClass(ChromaApi.CreateCollectionRequest.class);
        verify(chromaApi, times(1)).createCollection(eq(TENANT), eq(DATABASE), captor.capture());
        assertThat(captor.getValue().name()).isEqualTo(COLLECTION);
        assertThat(captor.getValue().metadata()).containsEntry("hnsw:space", "cosine");
        verify(chromaApi, never()).getCollection(any(), any(), any());
    }

    @Test
    @DisplayName("createCollection 失败时用 getCollection 确认已存在，初始化成功后继续委托")
    void fallsBackToGetCollectionWhenCreateFails() {
        when(chromaApi.createCollection(
                        eq(TENANT), eq(DATABASE), any(ChromaApi.CreateCollectionRequest.class)))
                .thenThrow(
                        new RuntimeException("Collection [wanderchina_knowledge] already exists"));
        when(chromaApi.getCollection(TENANT, DATABASE, COLLECTION))
                .thenReturn(new ChromaApi.Collection("c-1", COLLECTION, Map.of()));

        index.upsert(List.of(new KnowledgeDocument("post:1#0", "post", "1", "正文")));

        verify(chromaApi).createCollection(eq(TENANT), eq(DATABASE), any());
        verify(chromaApi).getCollection(TENANT, DATABASE, COLLECTION);
        verify(vectorStore).add(anyList());

        when(chromaApi.getEmbeddings(
                        eq(TENANT),
                        eq(DATABASE),
                        eq("c-1"),
                        any(ChromaApi.GetEmbeddingsRequest.class)))
                .thenReturn(
                        new ChromaApi.GetEmbeddingResponse(
                                List.of(), List.of(), List.of(), List.of()));

        index.existingDocuments();

        verify(chromaApi)
                .getEmbeddings(
                        eq(TENANT),
                        eq(DATABASE),
                        eq("c-1"),
                        any(ChromaApi.GetEmbeddingsRequest.class));
    }

    @Test
    @DisplayName("create 与 getCollection 都失败时抛异常且不缓存，下次调用会重试初始化")
    void throwsAndDoesNotCacheWhenCreateAndGetBothFail() {
        when(chromaApi.createCollection(
                        eq(TENANT), eq(DATABASE), any(ChromaApi.CreateCollectionRequest.class)))
                .thenThrow(new RuntimeException("already exists"));
        when(chromaApi.getCollection(TENANT, DATABASE, COLLECTION))
                .thenThrow(new RuntimeException("does not exist"));

        assertThatThrownBy(
                        () ->
                                index.upsert(
                                        List.of(
                                                new KnowledgeDocument(
                                                        "post:1#0", "post", "1", "正文"))))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> index.search("故宫开放时间", 5, 0.5))
                .isInstanceOf(RuntimeException.class);

        verify(chromaApi, times(2))
                .createCollection(
                        eq(TENANT), eq(DATABASE), any(ChromaApi.CreateCollectionRequest.class));
        verify(vectorStore, never()).add(anyList());
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    @DisplayName(
            "upsert 把 KnowledgeDocument 映射为 Document（id/text/metadata sourceType、sourceId、chunkIndex）")
    @SuppressWarnings("unchecked")
    void upsertMapsKnowledgeDocumentToVectorDocument() {
        index.upsert(
                List.of(
                        new KnowledgeDocument("attraction:101#0", "attraction", "101", "景点：故宫博物院"),
                        new KnowledgeDocument("post:900#2", "post", "900", "正文块")));

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(captor.capture());
        List<Document> docs = captor.getValue();
        assertThat(docs).hasSize(2);

        Document first = docs.get(0);
        assertThat(first.getId()).isEqualTo("attraction:101#0");
        assertThat(first.getText()).isEqualTo("景点：故宫博物院");
        assertThat(first.getMetadata())
                .containsEntry("sourceType", "attraction")
                .containsEntry("sourceId", "101")
                .containsEntry("chunkIndex", "0");

        Document second = docs.get(1);
        assertThat(second.getId()).isEqualTo("post:900#2");
        assertThat(second.getText()).isEqualTo("正文块");
        assertThat(second.getMetadata())
                .containsEntry("sourceType", "post")
                .containsEntry("sourceId", "900")
                .containsEntry("chunkIndex", "2");
    }

    @Test
    @DisplayName("delete 委托给 VectorStore")
    void deleteDelegatesToVectorStore() {
        index.delete(List.of("post:900#0", "post:900#1"));

        verify(vectorStore).delete(List.of("post:900#0", "post:900#1"));
    }

    @Test
    @DisplayName("search 组装 SearchRequest（query/topK/threshold）并返回命中 id")
    void searchBuildsSearchRequestAndReturnsHitIds() {
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(
                        List.of(
                                Document.builder().id("post:1#0").text("命中一").build(),
                                Document.builder().id("attraction:2#1").text("命中二").build()));

        List<String> ids = index.search("故宫开放时间", 5, 0.5);

        assertThat(ids).containsExactly("post:1#0", "attraction:2#1");
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        SearchRequest request = captor.getValue();
        assertThat(request.getQuery()).isEqualTo("故宫开放时间");
        assertThat(request.getTopK()).isEqualTo(5);
        assertThat(request.getSimilarityThreshold()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("existingDocuments 用集合 id 按 limit=200、include DOCUMENTS 分页读取直到短页")
    void existingDocumentsPaginatesUntilShortPage() {
        List<String> firstIds = new ArrayList<>();
        List<String> firstDocuments = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            firstIds.add("post:" + i + "#0");
            firstDocuments.add("正文" + i);
        }
        when(chromaApi.getEmbeddings(
                        eq(TENANT),
                        eq(DATABASE),
                        eq(COLLECTION_ID),
                        any(ChromaApi.GetEmbeddingsRequest.class)))
                .thenReturn(
                        new ChromaApi.GetEmbeddingResponse(
                                firstIds, List.of(), firstDocuments, List.of()),
                        new ChromaApi.GetEmbeddingResponse(
                                List.of("attraction:1#0"), List.of(), List.of("景点正文"), List.of()));

        Map<String, String> existing = index.existingDocuments();

        assertThat(existing)
                .hasSize(201)
                .containsEntry("post:0#0", "正文0")
                .containsEntry("post:199#0", "正文199")
                .containsEntry("attraction:1#0", "景点正文");

        ArgumentCaptor<ChromaApi.GetEmbeddingsRequest> captor =
                ArgumentCaptor.forClass(ChromaApi.GetEmbeddingsRequest.class);
        verify(chromaApi, times(2))
                .getEmbeddings(eq(TENANT), eq(DATABASE), eq(COLLECTION_ID), captor.capture());
        List<ChromaApi.GetEmbeddingsRequest> requests = captor.getAllValues();

        assertThat(requests.get(0).limit()).isEqualTo(200);
        assertThat(requests.get(0).offset()).isZero();
        assertThat(requests.get(0).ids()).isNull();
        assertThat(requests.get(0).where()).isNull();
        assertThat(requests.get(0).include())
                .containsExactly(ChromaApi.QueryRequest.Include.DOCUMENTS);

        assertThat(requests.get(1).limit()).isEqualTo(200);
        assertThat(requests.get(1).offset()).isEqualTo(200);
        assertThat(requests.get(1).include())
                .containsExactly(ChromaApi.QueryRequest.Include.DOCUMENTS);
    }
}
