package com.learn.app.dto;

import java.util.List;

/**
 * 帖子详情响应，键集合恰为 10 项。
 *
 * <p>标识一律是十进制字符串；三个时间字段为 UTC ISO-8601 毫秒精度、以 {@code Z} 结尾，空值写 {@code null}。 不含 {@code
 * version}：本单元不做乐观锁，见 design D1 与「本单元不裁决的存储问题」。
 */
public record PostDetailResponse(
        String id,
        String authorId,
        String title,
        String content,
        String coverImage,
        List<String> tags,
        String status,
        String publishedAt,
        String createdAt,
        String updatedAt) {}
