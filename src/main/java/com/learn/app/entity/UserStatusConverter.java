package com.learn.app.entity;

import com.learn.app.auth.store.UserStatus;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Locale;

/**
 * 账号状态存对外的小写取值（{@code active} / {@code email_unverified} / {@code locked} / {@code deleted}）。
 *
 * <p>与 {@code auth-api} 的响应取值、迁移脚本的 CHECK 约束三处必须一致（见 design D6）。
 */
@Converter
public class UserStatusConverter implements AttributeConverter<UserStatus, String> {

    @Override
    public String convertToDatabaseColumn(UserStatus attribute) {
        return attribute == null ? null : attribute.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public UserStatus convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        return UserStatus.valueOf(dbData.toUpperCase(Locale.ROOT));
    }
}
