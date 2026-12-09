package com.learn.app.repository;

import com.learn.app.entity.PostEntity;
import java.util.List;

/** 一页帖子、满足条件的总数与有无下一页：同一次调用返回，避免分页与计数两次查询不一致。 */
public record PostPageResult(List<PostEntity> items, long total, boolean hasMore) {}
