package com.learn.app.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 助手消息角色存对外的小写字符串，与 {@code ck_assistant_messages_role} 的允许集合一致。 */
@Converter
public class AssistantMessageRoleConverter
        implements AttributeConverter<AssistantMessageRole, String> {

    @Override
    public String convertToDatabaseColumn(AssistantMessageRole attribute) {
        return attribute == null ? null : attribute.code();
    }

    @Override
    public AssistantMessageRole convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        AssistantMessageRole role = AssistantMessageRole.fromCode(dbData);
        if (role == null) {
            throw new IllegalArgumentException("库内出现未知的助手消息角色：" + dbData);
        }
        return role;
    }
}
