package com.learn.app.service;

import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import com.learn.app.repository.KnowledgeStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/**
 * 默认知识索引同步器：启动时全量对齐（{@link #reconcile()}），帖子写路径按帖子增量刷新（{@link #refreshPost(long)}）。
 *
 * <p>期望文档集合来自 {@link KnowledgeStore} 的可见公开行，经 {@link KnowledgeText} 模板与 {@link KnowledgeChunker}
 * 切分展开为块；与索引现有文档比对后只写缺失或正文变更的块，并清理多余 id（每批 upsert ≤ 10、delete ≤
 * 100）。全量同步失败只记告警不阻断启动，写路径增量失败由调用方处理，两者均由下次启动对齐修复。
 */
public class DefaultKnowledgeIndexer implements KnowledgeIndexer {

    private static final Logger log = LoggerFactory.getLogger(DefaultKnowledgeIndexer.class);

    private static final int PAGE_SIZE = 200;
    private static final int MAX_PAGES = 100;
    private static final int UPSERT_BATCH_SIZE = 10;
    private static final int DELETE_BATCH_SIZE = 100;
    private static final String ATTRACTION_SOURCE = "attraction";
    private static final String POST_SOURCE = "post";

    private final KnowledgeStore store;
    private final KnowledgeVectorIndex index;

    public DefaultKnowledgeIndexer(KnowledgeStore store, KnowledgeVectorIndex index) {
        this.store = store;
        this.index = index;
    }

    /** 启动完成后的全量对齐：异常只记告警（仅异常类名），不阻断启动。 */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        reconcile();
    }

    @Override
    public void reconcile() {
        try {
            alignAll();
        } catch (RuntimeException ex) {
            log.warn("assistant-rag 索引同步失败，已跳过: {}", ex.getClass().getSimpleName());
        }
    }

    @Override
    public void refreshPost(long postId) {
        Map<String, String> existing = index.existingDocuments();
        String prefix = POST_SOURCE + ":" + postId + "#";
        List<String> existingIds = new ArrayList<>();
        for (String id : existing.keySet()) {
            if (id.startsWith(prefix)) {
                existingIds.add(id);
            }
        }
        Optional<KnowledgePost> post = store.findPublishedPost(postId);
        if (post.isEmpty()) {
            deleteInBatches(existingIds);
            return;
        }
        Map<String, KnowledgeDocument> expected = new LinkedHashMap<>();
        addChunks(
                expected, POST_SOURCE, String.valueOf(postId), KnowledgeText.postText(post.get()));

        List<String> staleIds = new ArrayList<>();
        for (String id : existingIds) {
            if (!expected.containsKey(id)) {
                staleIds.add(id);
            }
        }
        deleteInBatches(staleIds);

        List<KnowledgeDocument> changed = new ArrayList<>();
        for (KnowledgeDocument document : expected.values()) {
            if (!Objects.equals(existing.get(document.id()), document.text())) {
                changed.add(document);
            }
        }
        upsertInBatches(changed);
    }

    private void alignAll() {
        Map<String, KnowledgeDocument> expected = new LinkedHashMap<>();
        collectAttractions(expected);
        collectPosts(expected);

        Map<String, String> existing = index.existingDocuments();
        List<String> staleIds = new ArrayList<>();
        for (String id : existing.keySet()) {
            if (!expected.containsKey(id)) {
                staleIds.add(id);
            }
        }
        deleteInBatches(staleIds);

        List<KnowledgeDocument> changed = new ArrayList<>();
        for (KnowledgeDocument document : expected.values()) {
            if (!Objects.equals(existing.get(document.id()), document.text())) {
                changed.add(document);
            }
        }
        upsertInBatches(changed);
    }

    private void collectAttractions(Map<String, KnowledgeDocument> expected) {
        for (int page = 0; page < MAX_PAGES; page++) {
            List<KnowledgeAttraction> rows =
                    store.loadVisibleAttractions(page * PAGE_SIZE, PAGE_SIZE);
            for (KnowledgeAttraction attraction : rows) {
                addChunks(
                        expected,
                        ATTRACTION_SOURCE,
                        String.valueOf(attraction.id()),
                        KnowledgeText.attractionText(attraction));
            }
            if (rows.size() < PAGE_SIZE) {
                break;
            }
        }
    }

    private void collectPosts(Map<String, KnowledgeDocument> expected) {
        for (int page = 0; page < MAX_PAGES; page++) {
            List<KnowledgePost> rows = store.loadPublishedPosts(page * PAGE_SIZE, PAGE_SIZE);
            for (KnowledgePost post : rows) {
                addChunks(
                        expected,
                        POST_SOURCE,
                        String.valueOf(post.id()),
                        KnowledgeText.postText(post));
            }
            if (rows.size() < PAGE_SIZE) {
                break;
            }
        }
    }

    private static void addChunks(
            Map<String, KnowledgeDocument> expected,
            String sourceType,
            String sourceId,
            String text) {
        List<String> chunks = KnowledgeChunker.chunk(text);
        for (int position = 0; position < chunks.size(); position++) {
            String id = sourceType + ":" + sourceId + "#" + position;
            expected.put(id, new KnowledgeDocument(id, sourceType, sourceId, chunks.get(position)));
        }
    }

    private void deleteInBatches(List<String> ids) {
        for (int from = 0; from < ids.size(); from += DELETE_BATCH_SIZE) {
            int to = Math.min(from + DELETE_BATCH_SIZE, ids.size());
            index.delete(List.copyOf(ids.subList(from, to)));
        }
    }

    private void upsertInBatches(List<KnowledgeDocument> documents) {
        for (int from = 0; from < documents.size(); from += UPSERT_BATCH_SIZE) {
            int to = Math.min(from + UPSERT_BATCH_SIZE, documents.size());
            index.upsert(List.copyOf(documents.subList(from, to)));
        }
    }
}
