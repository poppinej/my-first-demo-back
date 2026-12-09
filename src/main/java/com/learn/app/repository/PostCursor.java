package com.learn.app.repository;

import java.time.Instant;

/**
 * 游标里承载的排序位置：发布时间与标识二元组（design D4）。
 *
 * <p>发布时间单调不增、标识作并列消歧，两者一起才能稳定翻页。
 */
public record PostCursor(Instant publishedAt, long id) {}
