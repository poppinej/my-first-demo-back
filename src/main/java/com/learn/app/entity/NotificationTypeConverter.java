package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 通知类型存对外的小写字符串，与 {@code ck_notifications_type} 的允许集合一致。 */
@Converter
public class NotificationTypeConverter implements AttributeConverter<NotificationType, String> {

    @Override
    public String convertToDatabaseColumn(NotificationType attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public NotificationType convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        NotificationType type = NotificationType.fromCode(dbData);
        if (type == null) {
            throw new IllegalArgumentException("库内出现未知的通知类型：" + dbData);
        }
        return type;
    }
}
