package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 投票取值存对外的小写字符串，与 {@code ck_post_votes_type} 的允许集合一致。 */
@Converter
public class VoteTypeConverter implements AttributeConverter<VoteType, String> {

    @Override
    public String convertToDatabaseColumn(VoteType attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public VoteType convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        VoteType type = VoteType.fromCode(dbData);
        if (type == null) {
            throw new IllegalArgumentException("库内出现未知的投票取值：" + dbData);
        }
        return type;
    }
}
