package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 城市状态存对外的小写取值（{@code active} / {@code disabled}），与 CHECK 约束一致。
 *
 * <p>不存 {@code name()}：枚举改名会在不知不觉中改变库内数据，而对外契约才是稳定面（沿用 {@link PostStatusConverter} 先例）。
 */
@Converter
public class CityStatusConverter implements AttributeConverter<CityStatus, String> {

    @Override
    public String convertToDatabaseColumn(CityStatus attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public CityStatus convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        CityStatus status = CityStatus.fromCode(dbData);
        if (status == null) {
            throw new IllegalArgumentException("库内出现未知的城市状态：" + dbData);
        }
        return status;
    }
}
