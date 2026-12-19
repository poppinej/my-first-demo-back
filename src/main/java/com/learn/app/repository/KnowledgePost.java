package com.learn.app.repository;

import java.util.List;

/**
 * 知识索引与检索使用的帖子公开资料快照：只含已发布且未软删除的行。
 *
 * @param tags 小写 kebab-case 标签，按原顺序保留
 */
public record KnowledgePost(long id, String title, String content, List<String> tags) {

    public KnowledgePost {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
