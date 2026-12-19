package com.learn.app.service;

/** 知识索引同步端口：启动全量对齐 + 帖子写路径增量刷新。 */
public interface KnowledgeIndexer {

    /** 启动全量对齐：补齐缺失或正文变更的文档块，并清理索引中不再对应公开内容的文档。 */
    void reconcile();

    /** 帖子写路径增量：按该帖子最新可见性刷新其全部文档块（不可见则删除）。 */
    void refreshPost(long postId);
}
