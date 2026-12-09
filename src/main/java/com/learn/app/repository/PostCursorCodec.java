package com.learn.app.repository;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/**
 * 列表游标的不透明编解码：{@code Base64URL(publishedAtEpochMillis + ":" + id)}，不带填充（design D4）。
 *
 * <p>对外不带时间与标识的可读拼接串；解码失败一律回到 {@code 40000} 且 {@code field=cursor}， 不把 Base64 细节泄漏成 500。
 */
public final class PostCursorCodec {

    private static final char SEPARATOR = ':';

    private PostCursorCodec() {}

    public static String encode(PostCursor cursor) {
        String raw = cursor.publishedAt().toEpochMilli() + String.valueOf(SEPARATOR) + cursor.id();
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static PostCursor decode(String encoded) {
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            throw rejected();
        }
        int separator = raw.indexOf(SEPARATOR);
        if (separator <= 0 || separator == raw.length() - 1) {
            throw rejected();
        }
        try {
            long millis = Long.parseLong(raw.substring(0, separator));
            long id = Long.parseLong(raw.substring(separator + 1));
            return new PostCursor(Instant.ofEpochMilli(millis), id);
        } catch (NumberFormatException malformed) {
            throw rejected();
        }
    }

    private static BusinessException rejected() {
        return new BusinessException(
                ErrorCode.INVALID_PARAM,
                "游标格式非法",
                new FieldViolationPayload(
                        List.of(new FieldViolation("cursor", "游标必须是列表返回的 nextCursor"))));
    }
}
