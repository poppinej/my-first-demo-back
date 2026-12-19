package com.learn.app.service;

import com.learn.app.config.AssistantProperties;
import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import com.learn.app.repository.KnowledgeStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 向量知识检索：把窗口消息拼成查询文本，检索向量索引并按命中 id 回表取最新可见正文块。
 *
 * <p>流程（design D5）：取窗口末尾至多 4 条非空消息按时间正序换行拼接 -> 以 {@code ragTopK} 与阈值为参数检索 -> 解析文档 id ->
 * 同源去重保留首次出现（相似度最高）的块 -> 回表只留可见行并按最新正文重切分取对应块（越界 跳过）-> 截断到 {@code ragTopK} -> 单条/总长 code point
 * 预算（超长以 … 收尾）。
 */
public class VectorKnowledgeRetriever implements KnowledgeRetriever {

    /** 参与查询文本拼接的窗口末尾非空消息条数（不含 system）。 */
    static final int QUERY_TAIL_MESSAGES = 4;

    private final KnowledgeVectorIndex index;
    private final KnowledgeStore store;
    private final AssistantProperties properties;

    public VectorKnowledgeRetriever(
            KnowledgeVectorIndex index, KnowledgeStore store, AssistantProperties properties) {
        this.index = index;
        this.store = store;
        this.properties = properties;
    }

    @Override
    public List<KnowledgeItem> retrieve(List<AssistantPromptMessage> windowMessages) {
        String query = buildQuery(windowMessages);
        if (query.isEmpty()) {
            return List.of();
        }
        List<String> hits =
                index.search(query, properties.ragTopK(), properties.ragSimilarityThreshold());
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        Map<SourceKey, Integer> chunksBySource = deduplicate(hits);
        if (chunksBySource.isEmpty()) {
            return List.of();
        }
        List<KnowledgeItem> items = loadVisibleItems(chunksBySource);
        if (items.size() > properties.ragTopK()) {
            items = items.subList(0, properties.ragTopK());
        }
        return applyBudget(items);
    }

    /** 末 4 条非空消息按时间正序换行拼接；没有可用消息时返回空串。 */
    private static String buildQuery(List<AssistantPromptMessage> windowMessages) {
        if (windowMessages == null || windowMessages.isEmpty()) {
            return "";
        }
        List<String> selected = new ArrayList<>();
        for (int i = windowMessages.size() - 1;
                i >= 0 && selected.size() < QUERY_TAIL_MESSAGES;
                i--) {
            AssistantPromptMessage message = windowMessages.get(i);
            if (message == null || message.content() == null || message.content().isBlank()) {
                continue;
            }
            selected.add(message.content());
        }
        Collections.reverse(selected);
        return String.join("\n", selected);
    }

    /** 解析文档 id 并同源去重：保留首次出现的 chunkIndex（search 结果按相似度降序）。 */
    private static Map<SourceKey, Integer> deduplicate(List<String> hits) {
        Map<SourceKey, Integer> deduplicated = new LinkedHashMap<>();
        for (String hit : hits) {
            ParsedHit parsed = ParsedHit.parse(hit);
            if (parsed == null) {
                continue;
            }
            deduplicated.putIfAbsent(
                    new SourceKey(parsed.kind(), parsed.sourceId()), parsed.chunkIndex());
        }
        return deduplicated;
    }

    /** 回表取可见最新记录，按最新正文重新模板化并切分取对应块；来源不可见或块越界则跳过。 */
    private List<KnowledgeItem> loadVisibleItems(Map<SourceKey, Integer> chunksBySource) {
        List<Long> attractionIds = new ArrayList<>();
        List<Long> postIds = new ArrayList<>();
        for (SourceKey key : chunksBySource.keySet()) {
            if (key.kind() == KnowledgeKind.ATTRACTION) {
                attractionIds.add(key.sourceId());
            } else {
                postIds.add(key.sourceId());
            }
        }
        Map<Long, KnowledgeAttraction> attractions = new HashMap<>();
        if (!attractionIds.isEmpty()) {
            for (KnowledgeAttraction attraction :
                    store.loadVisibleAttractionsByIds(attractionIds)) {
                attractions.put(attraction.id(), attraction);
            }
        }
        Map<Long, KnowledgePost> posts = new HashMap<>();
        if (!postIds.isEmpty()) {
            for (KnowledgePost post : store.loadPublishedPostsByIds(postIds)) {
                posts.put(post.id(), post);
            }
        }

        List<KnowledgeItem> items = new ArrayList<>();
        for (Map.Entry<SourceKey, Integer> entry : chunksBySource.entrySet()) {
            SourceKey key = entry.getKey();
            int chunkIndex = entry.getValue();
            if (key.kind() == KnowledgeKind.ATTRACTION) {
                KnowledgeAttraction attraction = attractions.get(key.sourceId());
                if (attraction == null) {
                    continue;
                }
                String chunk = chunkAt(KnowledgeText.attractionText(attraction), chunkIndex);
                if (chunk == null) {
                    continue;
                }
                items.add(new KnowledgeItem(KnowledgeKind.ATTRACTION, attraction.name(), chunk));
            } else {
                KnowledgePost post = posts.get(key.sourceId());
                if (post == null) {
                    continue;
                }
                String chunk = chunkAt(KnowledgeText.postText(post), chunkIndex);
                if (chunk == null) {
                    continue;
                }
                items.add(new KnowledgeItem(KnowledgeKind.POST, post.title(), chunk));
            }
        }
        return items;
    }

    private static String chunkAt(String text, int chunkIndex) {
        List<String> chunks = KnowledgeChunker.chunk(text);
        return chunkIndex >= 0 && chunkIndex < chunks.size() ? chunks.get(chunkIndex) : null;
    }

    /**
     * 应用单条与总长预算：按相似度次序依次加入，超出剩余额度的条目截到剩余额度后停止，剩余额度 ≤ 0 即止。
     *
     * <p>预算口径为来源名 + 正文的 code point 数，不含资料块固定引导语。
     */
    private List<KnowledgeItem> applyBudget(List<KnowledgeItem> items) {
        int itemMax = properties.ragMaxItemChars();
        int remaining = properties.ragMaxTotalChars();
        List<KnowledgeItem> budgeted = new ArrayList<>();
        for (KnowledgeItem item : items) {
            if (remaining <= 0) {
                break;
            }
            int fullLength = codePointLength(item.sourceName()) + codePointLength(item.body());
            int boundedLength = Math.min(fullLength, itemMax);
            if (boundedLength > remaining) {
                budgeted.add(fit(item, remaining));
                break;
            }
            budgeted.add(fit(item, itemMax));
            remaining -= boundedLength;
        }
        return List.copyOf(budgeted);
    }

    /** 把一条资料压进给定预算：尽量保留来源名，剩余额度给正文；超长以 … 收尾。 */
    private static KnowledgeItem fit(KnowledgeItem item, int budget) {
        String name = item.sourceName() == null ? "" : item.sourceName();
        String body = item.body() == null ? "" : item.body();
        int nameLength = codePointLength(name);
        if (nameLength >= budget) {
            return new KnowledgeItem(item.kind(), truncate(name, budget), "");
        }
        return new KnowledgeItem(item.kind(), name, truncate(body, budget - nameLength));
    }

    private static int codePointLength(String text) {
        return text == null ? 0 : text.codePointCount(0, text.length());
    }

    private static String truncate(String text, int maxCodePoints) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (codePointLength(text) <= maxCodePoints) {
            return text;
        }
        if (maxCodePoints <= 1) {
            return "…";
        }
        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints - 1)) + "…";
    }

    private record SourceKey(KnowledgeKind kind, long sourceId) {}

    /** 解析后的命中标识：{@code attraction:{id}#{chunkIndex}} 或 {@code post:{id}#{chunkIndex}}。 */
    private record ParsedHit(KnowledgeKind kind, long sourceId, int chunkIndex) {

        static ParsedHit parse(String id) {
            if (id == null) {
                return null;
            }
            int hash = id.indexOf('#');
            if (hash <= 0 || hash == id.length() - 1) {
                return null;
            }
            String prefix = id.substring(0, hash);
            String chunkPart = id.substring(hash + 1);
            int colon = prefix.indexOf(':');
            if (colon <= 0) {
                return null;
            }
            KnowledgeKind kind;
            switch (prefix.substring(0, colon)) {
                case "attraction" -> kind = KnowledgeKind.ATTRACTION;
                case "post" -> kind = KnowledgeKind.POST;
                default -> {
                    return null;
                }
            }
            try {
                long sourceId = Long.parseLong(prefix.substring(colon + 1));
                int chunkIndex = Integer.parseInt(chunkPart);
                if (sourceId < 0 || chunkIndex < 0) {
                    return null;
                }
                return new ParsedHit(kind, sourceId, chunkIndex);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
    }
}
