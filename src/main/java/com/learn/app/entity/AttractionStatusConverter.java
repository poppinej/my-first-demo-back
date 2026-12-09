package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 景点状态存对外的小写取值（{@code draft} / {@code published} / {@code archived}），与 CHECK 约束一致。 */
@Converter
public class AttractionStatusConverter implements AttributeConverter<AttractionStatus, String> {

    @Override
    public String convertToDatabaseColumn(AttractionStatus attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public AttractionStatus convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        AttractionStatus status = AttractionStatus.fromCode(dbData);
        if (status == null) {
            throw new IllegalArgumentException("库内出现未知的景点状态：" + dbData);
        }
        return status;
    }
}
