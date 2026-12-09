package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 景点主题存对外的小写取值（{@code history} / {@code nature} / {@code city-walk} / {@code food}），与 CHECK 约束一致。
 */
@Converter
public class AttractionTopicConverter implements AttributeConverter<AttractionTopic, String> {

    @Override
    public String convertToDatabaseColumn(AttractionTopic attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public AttractionTopic convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        AttractionTopic topic = AttractionTopic.fromCode(dbData);
        if (topic == null) {
            throw new IllegalArgumentException("库内出现未知的景点主题：" + dbData);
        }
        return topic;
    }
}
