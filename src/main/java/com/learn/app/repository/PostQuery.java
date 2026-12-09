package com.learn.app.repository;

import org.springframework.lang.Nullable;

/**
 * 公开列表的一次查询参数。
 *
 * <p>{@code tag} 为空表示不筛选；{@code cursor} 为空表示按页码翻页，非空时只与 {@link PostSort#LATEST} 组合（design D4 /
 * D5）。{@code page} 在游标模式下回显为请求值。
 */
public record PostQuery(
        int page, int size, @Nullable String tag, PostSort sort, @Nullable PostCursor cursor) {

    public PostQuery {
        sort = sort == null ? PostSort.LATEST : sort;
    }

    /** 游标模式：页码不参与翻页。 */
    public boolean cursorMode() {
        return cursor != null;
    }

    /** 偏移量按 64 位算：超大页码不会整型溢出退回第一页。 */
    public long offset() {
        return Math.max(0L, ((long) page - 1) * size);
    }
}
