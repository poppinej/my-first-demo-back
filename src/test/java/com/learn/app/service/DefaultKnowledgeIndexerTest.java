package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import com.learn.app.support.FakeKnowledgeStore;
import com.learn.app.support.FakeKnowledgeVectorIndex;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** 验收索引同步：启动全量对齐（reconcile）、帖子增量刷新（refreshPost）与启动监听容错。 */
class DefaultKnowledgeIndexerTest {

    private static final String LONG_POST_CONTENT = "故宫博物院位于北京，开放时间 08:30-17:00。".repeat(100);

    private final FakeKnowledgeStore store = new FakeKnowledgeStore();
    private final FakeKnowledgeVectorIndex index = new FakeKnowledgeVectorIndex();
    private final DefaultKnowledgeIndexer indexer = new DefaultKnowledgeIndexer(store, index);

    @BeforeEach
    void setUp() {
        store.reset();
        index.reset();
    }

    @Test
    @DisplayName("reconcile 把景点与帖子按模板与切分展开为期望文档并 upsert 缺失项")
    void reconcileExpandsExpectedDocumentsAndUpsertsMissing() {
        KnowledgeAttraction attraction = attraction(101L, "故宫博物院");
        KnowledgePost post = new KnowledgePost(900L, "北京三日游", "第一天去故宫", List.of("city-walk"));
        store.putAttractions(attraction);
        store.putPosts(post);

        indexer.reconcile();

        assertThat(index.documents().keySet())
                .containsExactlyInAnyOrder("attraction:101#0", "post:900#0");
        assertThat(index.documents().get("attraction:101#0"))
                .isEqualTo(
                        new KnowledgeDocument(
                                "attraction:101#0",
                                "attraction",
                                "101",
                                KnowledgeText.attractionText(attraction)));
        assertThat(index.documents().get("post:900#0"))
                .isEqualTo(
                        new KnowledgeDocument(
                                "post:900#0", "post", "900", KnowledgeText.postText(post)));
        assertThat(index.upsertBatches())
                .isNotEmpty()
                .allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(10));
        assertThat(index.deleteBatches()).isEmpty();
    }

    @Test
    @DisplayName("reconcile 对正文变更 upsert、对多余旧块 delete（含正文变短后的旧块）")
    void reconcileUpsertsChangedTextAndDeletesStaleChunks() {
        KnowledgePost shortPost = new KnowledgePost(900L, "北京三日游", "短正文", List.of());
        store.putPosts(shortPost);
        index.seed(
                new KnowledgeDocument("post:900#0", "post", "900", "旧正文"),
                new KnowledgeDocument("post:900#1", "post", "900", "旧块一"),
                new KnowledgeDocument("post:900#2", "post", "900", "旧块二"));

        indexer.reconcile();

        assertThat(index.documents().keySet()).containsOnly("post:900#0");
        assertThat(index.documents().get("post:900#0").text())
                .isEqualTo(KnowledgeText.postText(shortPost));
        List<String> deleted = index.deleteBatches().stream().flatMap(List::stream).toList();
        assertThat(deleted).containsExactlyInAnyOrder("post:900#1", "post:900#2");
        List<String> upserted =
                index.upsertBatches().stream()
                        .flatMap(List::stream)
                        .map(KnowledgeDocument::id)
                        .toList();
        assertThat(upserted).containsExactly("post:900#0");
    }

    @Test
    @DisplayName("reconcile 正文未变的文档跳过，不产生 upsert 与 delete")
    void reconcileSkipsUnchangedDocuments() {
        KnowledgeAttraction attraction = attraction(101L, "故宫博物院");
        KnowledgePost post = new KnowledgePost(900L, "北京三日游", "第一天去故宫", List.of());
        store.putAttractions(attraction);
        store.putPosts(post);
        index.seed(
                new KnowledgeDocument(
                        "attraction:101#0",
                        "attraction",
                        "101",
                        KnowledgeText.attractionText(attraction)),
                new KnowledgeDocument("post:900#0", "post", "900", KnowledgeText.postText(post)));

        indexer.reconcile();

        assertThat(index.upsertBatches()).isEmpty();
        assertThat(index.deleteBatches()).isEmpty();
        assertThat(index.documents().keySet())
                .containsExactlyInAnyOrder("attraction:101#0", "post:900#0");
    }

    @Test
    @DisplayName("reconcile 清理多余文档时每批 delete 不超过 100 条")
    void reconcileDeletesStaleIdsInBatchesOfAtMostHundred() {
        store.putPosts(new KnowledgePost(900L, "保留帖", "正文", List.of()));
        for (int i = 0; i < 250; i++) {
            long id = 10_000L + i;
            index.seed(
                    new KnowledgeDocument("post:" + id + "#0", "post", String.valueOf(id), "旧正文"));
        }

        indexer.reconcile();

        assertThat(index.documents().keySet()).containsOnly("post:900#0");
        List<List<String>> deleteBatches = index.deleteBatches();
        assertThat(deleteBatches).hasSizeGreaterThanOrEqualTo(3);
        assertThat(deleteBatches)
                .allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(100));
        List<String> deleted = deleteBatches.stream().flatMap(List::stream).toList();
        assertThat(deleted).hasSize(250).doesNotContain("post:900#0");
    }

    @Test
    @DisplayName("reconcile 写入缺失文档时每批 upsert 不超过 10 条")
    void reconcileUpsertsMissingDocumentsInBatchesOfAtMostTen() {
        for (int i = 0; i < 25; i++) {
            store.putPosts(new KnowledgePost(1000L + i, "帖子 " + i, "正文内容", List.of()));
        }

        indexer.reconcile();

        assertThat(index.documents()).hasSize(25);
        List<List<KnowledgeDocument>> upsertBatches = index.upsertBatches();
        assertThat(upsertBatches).hasSizeGreaterThanOrEqualTo(3);
        assertThat(upsertBatches)
                .allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(10));
        assertThat(index.deleteBatches()).isEmpty();
    }

    @Test
    @DisplayName("reconcile 按每页 200 分页读取来源，直到返回不足一页")
    void reconcileReadsSourcesInPagesOfTwoHundred() {
        for (int i = 0; i < 201; i++) {
            store.putPosts(new KnowledgePost(2000L + i, "帖子 " + i, "正文", List.of()));
        }

        indexer.reconcile();

        assertThat(store.pageCalls())
                .contains(
                        new FakeKnowledgeStore.PageCall("attraction", 0, 200),
                        new FakeKnowledgeStore.PageCall("post", 0, 200),
                        new FakeKnowledgeStore.PageCall("post", 200, 200));
        assertThat(index.documents()).hasSize(201);
    }

    @Test
    @DisplayName("refreshPost 可见：upsert 新增或变更块并清理多余旧块，其他来源不动")
    void refreshPostUpsertsNewChunksAndDeletesStaleOnes() {
        KnowledgePost longPost = new KnowledgePost(900L, "长攻略", LONG_POST_CONTENT, List.of("deep"));
        store.putPosts(longPost);
        List<String> expectedChunks = KnowledgeChunker.chunk(KnowledgeText.postText(longPost));
        assertThat(expectedChunks).hasSizeGreaterThan(1);
        index.seed(
                new KnowledgeDocument("attraction:1#0", "attraction", "1", "景点资料"),
                new KnowledgeDocument("post:900#0", "post", "900", expectedChunks.get(0)),
                new KnowledgeDocument("post:900#1", "post", "900", "旧块一"),
                new KnowledgeDocument("post:900#9", "post", "900", "旧的多余块"),
                new KnowledgeDocument("post:901#0", "post", "901", "别的帖子"));

        indexer.refreshPost(900L);

        int expectedCount = expectedChunks.size();
        assertThat(index.documents()).hasSize(2 + expectedCount);
        for (int i = 0; i < expectedCount; i++) {
            assertThat(index.documents().get("post:900#" + i))
                    .isEqualTo(
                            new KnowledgeDocument(
                                    "post:900#" + i, "post", "900", expectedChunks.get(i)));
        }
        assertThat(index.documents()).containsKeys("attraction:1#0", "post:901#0");
        assertThat(index.documents()).doesNotContainKey("post:900#9");

        List<String> deleted = index.deleteBatches().stream().flatMap(List::stream).toList();
        assertThat(deleted).containsExactly("post:900#9");
        List<String> upserted =
                index.upsertBatches().stream()
                        .flatMap(List::stream)
                        .map(KnowledgeDocument::id)
                        .toList();
        assertThat(upserted).doesNotContain("post:900#0").contains("post:900#1");
        for (int i = 2; i < expectedCount; i++) {
            assertThat(upserted).contains("post:900#" + i);
        }
        assertThat(index.upsertBatches())
                .allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(10));
    }

    @Test
    @DisplayName("refreshPost 不可见：删除该帖子全部块；没有旧块时不产生删除调用")
    void refreshPostDeletesAllChunksWhenPostNotVisible() {
        index.seed(
                new KnowledgeDocument("post:900#0", "post", "900", "块一"),
                new KnowledgeDocument("post:900#1", "post", "900", "块二"),
                new KnowledgeDocument("post:901#0", "post", "901", "别的帖子"));

        indexer.refreshPost(900L);

        assertThat(index.documents().keySet()).containsOnly("post:901#0");
        List<String> deleted = index.deleteBatches().stream().flatMap(List::stream).toList();
        assertThat(deleted).containsExactlyInAnyOrder("post:900#0", "post:900#1");
        assertThat(index.upsertBatches()).isEmpty();

        indexer.refreshPost(900L);

        assertThat(index.deleteBatches()).hasSize(1);
    }

    @Test
    @DisplayName("reconcile 遇到索引异常只记 warn（仅异常类名）不抛出")
    void reconcileLogsWarnAndDoesNotThrowWhenIndexFails() {
        store.putAttractions(attraction(101L, "故宫博物院"));
        index.failWith(new IllegalStateException("chroma down: secret-detail"));

        Logger logger = (Logger) LoggerFactory.getLogger(DefaultKnowledgeIndexer.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(indexer::reconcile).doesNotThrowAnyException();
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
                .anySatisfy(
                        event -> {
                            assertThat(event.getLevel()).isEqualTo(Level.WARN);
                            assertThat(event.getFormattedMessage())
                                    .contains("assistant-rag 索引同步失败，已跳过: IllegalStateException")
                                    .doesNotContain("secret-detail");
                        });
    }

    @Test
    @DisplayName("启动监听触发 reconcile：正常对齐索引，异常也不抛出")
    void onApplicationReadyTriggersReconcileAndSwallowsFailure() {
        KnowledgeAttraction attraction = attraction(101L, "故宫博物院");
        store.putAttractions(attraction);
        index.seed(new KnowledgeDocument("post:9#0", "post", "9", "过期文档"));

        indexer.onApplicationReady();

        assertThat(index.documents().keySet()).containsOnly("attraction:101#0");
        assertThat(index.upsertBatches()).isNotEmpty();

        index.failWith(new IllegalStateException("chroma down"));
        assertThatCode(indexer::onApplicationReady).doesNotThrowAnyException();
    }

    private static KnowledgeAttraction attraction(long id, String name) {
        return new KnowledgeAttraction(
                id, name, "北京", "history", "简介", "地址", "08:30-17:00", "60 元", "详细介绍");
    }
}
