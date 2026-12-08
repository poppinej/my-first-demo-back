package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 帖子状态存对外的小写取值（{@code draft} / {@code published}），与 CHECK 约束一致。
 *
 * <p>不存 {@code name()}：枚举改名会在不知不觉中改变库内数据，而对外契约才是稳定面（见 design D6）。
 */
@Converter
public class PostStatusConverter implements AttributeConverter<PostStatus, String> {

    @Override
    public String convertToDatabaseColumn(PostStatus attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public PostStatus convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        PostStatus status = PostStatus.fromCode(dbData);
        if (status == null) {
            throw new IllegalArgumentException("库内出现未知的帖子状态：" + dbData);
        }
        return status;
    }
}
