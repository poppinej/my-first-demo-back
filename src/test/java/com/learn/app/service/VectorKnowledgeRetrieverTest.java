package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.config.AssistantProperties;
import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import com.learn.app.support.FakeKnowledgeStore;
import com.learn.app.support.FakeKnowledgeVectorIndex;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收向量检索流程：查询组装、同源去重、回表取块、Top-K 截断与 code point 预算。 */
class VectorKnowledgeRetrieverTest {

    private FakeKnowledgeVectorIndex index;
    private FakeKnowledgeStore store;

    @BeforeEach
    void setUp() {
        index = new FakeKnowledgeVectorIndex();
        store = new FakeKnowledgeStore();
    }

    @Test
    @DisplayName("查询文本取窗口末 4 条非空消息按时间正序换行拼接，并以 ragTopK 与阈值传参")
    void buildsQueryFromLastFourNonBlankMessages() {
        store.putAttractions(attraction(1L, "故宫博物院", "简介"));
        index.respondSearch("attraction:1#0");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 800, 3000);

        List<AssistantPromptMessage> window =
                List.of(
                        user("第一条"),
                        assistant("第二条"),
                        user("   "),
                        user("第三条"),
                        assistant(""),
                        user("第四条"),
                        assistant("第五条"));

        retriever.retrieve(window);

        assertThat(index.searchCalls()).hasSize(1);
        FakeKnowledgeVectorIndex.SearchCall call = index.searchCalls().get(0);
        assertThat(call.query()).isEqualTo("第二条\n第三条\n第四条\n第五条");
        assertThat(call.topK()).isEqualTo(5);
        assertThat(call.minSimilarity()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("空窗口或全部空消息直接返回空列表，不发起向量查询")
    void emptyWindowReturnsEmptyWithoutSearch() {
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 800, 3000);

        assertThat(retriever.retrieve(List.of())).isEmpty();
        assertThat(retriever.retrieve(List.of(user(" "), assistant(""), user(null)))).isEmpty();
        assertThat(index.searchCalls()).isEmpty();
    }

    @Test
    @DisplayName("向量查询无命中时返回空列表")
    void noHitsReturnsEmpty() {
        index.respondSearch();
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 800, 3000);

        assertThat(retriever.retrieve(List.of(user("你好")))).isEmpty();
    }

    @Test
    @DisplayName("解析景点与帖子命中的块 id，回表组装最新来源名与模板正文")
    void resolvesAttractionAndPostHitsFromStore() {
        KnowledgeAttraction attraction = attraction(101L, "故宫博物院", "明清两代皇宫");
        KnowledgePost post = new KnowledgePost(202L, "北京三日游攻略", "第一天去故宫", List.of("beijing"));
        store.putAttractions(attraction);
        store.putPosts(post);
        index.respondSearch("attraction:101#0", "post:202#0");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 800, 3000);

        List<KnowledgeItem> items = retriever.retrieve(List.of(user("故宫怎么玩")));

        assertThat(items)
                .containsExactly(
                        new KnowledgeItem(
                                KnowledgeKind.ATTRACTION,
                                "故宫博物院",
                                KnowledgeText.attractionText(attraction)),
                        new KnowledgeItem(
                                KnowledgeKind.POST, "北京三日游攻略", KnowledgeText.postText(post)));
    }

    @Test
    @DisplayName("非法 id 与回表不可见的来源被忽略")
    void ignoresMalformedIdsAndInvisibleSources() {
        store.putPosts(new KnowledgePost(202L, "已撤回的帖子", "不该出现", List.of("beijing")));
        store.removePost(202L);
        index.respondSearch("bogus", "attraction:999#0", "attraction:101#x", "post:202#0");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 800, 3000);

        assertThat(retriever.retrieve(List.of(user("查询")))).isEmpty();
    }

    @Test
    @DisplayName("同一来源多块命中只保留首次出现（相似度最高）的块")
    void deduplicatesSameSourceKeepingFirstHit() {
        KnowledgePost post =
                new KnowledgePost(
                        300L, "长攻略", "故宫博物院位于北京，开放时间 08:30-17:00。".repeat(150), List.of("beijing"));
        store.putPosts(post);
        List<String> chunks = KnowledgeChunker.chunk(KnowledgeText.postText(post));
        assertThat(chunks.size()).isGreaterThanOrEqualTo(3);
        index.respondSearch("post:300#2", "post:300#0", "post:300#1");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 4000, 20000);

        List<KnowledgeItem> items = retriever.retrieve(List.of(user("开放时间")));

        assertThat(items)
                .containsExactly(new KnowledgeItem(KnowledgeKind.POST, "长攻略", chunks.get(2)));
    }

    @Test
    @DisplayName("回表按最新正文重切分取对应块，chunkIndex 越界时跳过该条")
    void skipsHitWhenChunkIndexOutOfRangeAfterContentShortened() {
        store.putPosts(new KnowledgePost(300L, "变短的攻略", "只有一段正文", List.of("beijing")));
        index.respondSearch("post:300#3");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 800, 3000);

        assertThat(retriever.retrieve(List.of(user("查询")))).isEmpty();
    }

    @Test
    @DisplayName("命中条目多于 ragTopK 时按相似度次序截断，并以配置值传参")
    void truncatesHitsToConfiguredTopK() {
        store.putAttractions(
                attraction(1L, "景点一", "简介一"),
                attraction(2L, "景点二", "简介二"),
                attraction(3L, "景点三", "简介三"));
        index.respondSearch("attraction:1#0", "attraction:2#0", "attraction:3#0");
        VectorKnowledgeRetriever retriever = retriever(2, 0.7, 800, 3000);

        List<KnowledgeItem> items = retriever.retrieve(List.of(user("查询")));

        assertThat(items).extracting(KnowledgeItem::sourceName).containsExactly("景点一", "景点二");
        assertThat(index.searchCalls().get(0).topK()).isEqualTo(2);
        assertThat(index.searchCalls().get(0).minSimilarity()).isEqualTo(0.7);
    }

    @Test
    @DisplayName("单条资料文本（来源名 + 正文）超过 ragMaxItemChars 时按 code point 截断并以 … 收尾")
    void truncatesEachItemToMaxItemCharsByCodePoint() {
        KnowledgeAttraction attraction = attraction(1L, "故宫博物院", "😀".repeat(150));
        store.putAttractions(attraction);
        index.respondSearch("attraction:1#0");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 100, 3000);

        List<KnowledgeItem> items = retriever.retrieve(List.of(user("查询")));

        assertThat(items).hasSize(1);
        KnowledgeItem item = items.get(0);
        assertThat(item.sourceName()).isEqualTo("故宫博物院");
        assertThat(codePoints(item.sourceName()) + codePoints(item.body())).isEqualTo(100);
        assertThat(item.body()).endsWith("…");
        String expectedBody =
                truncateCodePoints(
                        KnowledgeText.attractionText(attraction), 100 - codePoints("故宫博物院"));
        assertThat(item.body()).isEqualTo(expectedBody);
    }

    @Test
    @DisplayName("资料总长超过 ragMaxTotalChars 时按相似度次序截断到剩余额度后停止")
    void truncatesTotalBudgetAndStops() {
        KnowledgeAttraction first = attraction(1L, "第一景点", "甲".repeat(130));
        KnowledgeAttraction second = attraction(2L, "第二景点", "乙".repeat(130));
        KnowledgeAttraction third = attraction(3L, "第三景点", "丙".repeat(130));
        KnowledgeAttraction fourth = attraction(4L, "第四景点", "丁".repeat(130));
        store.putAttractions(first, second, third, fourth);
        index.respondSearch("attraction:1#0", "attraction:2#0", "attraction:3#0", "attraction:4#0");
        VectorKnowledgeRetriever retriever = retriever(5, 0.5, 4000, 500);

        List<KnowledgeItem> items = retriever.retrieve(List.of(user("查询")));

        String firstBody = KnowledgeText.attractionText(first);
        String secondBody = KnowledgeText.attractionText(second);
        int remaining =
                500
                        - (codePoints("第一景点") + codePoints(firstBody))
                        - (codePoints("第二景点") + codePoints(secondBody));
        assertThat(remaining).isGreaterThan(10);
        assertThat(items).hasSize(3);
        assertThat(items.get(0))
                .isEqualTo(new KnowledgeItem(KnowledgeKind.ATTRACTION, "第一景点", firstBody));
        assertThat(items.get(1))
                .isEqualTo(new KnowledgeItem(KnowledgeKind.ATTRACTION, "第二景点", secondBody));
        assertThat(items.get(2).sourceName()).isEqualTo("第三景点");
        assertThat(items.get(2).body()).endsWith("…");
        assertThat(codePoints(items.get(2).sourceName()) + codePoints(items.get(2).body()))
                .isEqualTo(remaining);
        assertThat(items.get(2).body())
                .isEqualTo(
                        truncateCodePoints(
                                KnowledgeText.attractionText(third),
                                remaining - codePoints("第三景点")));
    }

    private VectorKnowledgeRetriever retriever(
            int topK, double threshold, int maxItemChars, int maxTotalChars) {
        AssistantProperties properties =
                new AssistantProperties(
                        "test-key", 20, true, topK, threshold, maxItemChars, maxTotalChars);
        return new VectorKnowledgeRetriever(index, store, properties);
    }

    private static KnowledgeAttraction attraction(long id, String name, String description) {
        return new KnowledgeAttraction(
                id, name, "北京", "history", "简介", "景山前街 4 号", "08:30-17:00", "60 元", description);
    }

    private static AssistantPromptMessage user(String content) {
        return new AssistantPromptMessage(AssistantPromptMessage.Role.USER, content);
    }

    private static AssistantPromptMessage assistant(String content) {
        return new AssistantPromptMessage(AssistantPromptMessage.Role.ASSISTANT, content);
    }

    private static int codePoints(String text) {
        return text.codePointCount(0, text.length());
    }

    private static String truncateCodePoints(String text, int maxCodePoints) {
        if (codePoints(text) <= maxCodePoints) {
            return text;
        }
        if (maxCodePoints <= 1) {
            return "…";
        }
        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints - 1)) + "…";
    }
}
