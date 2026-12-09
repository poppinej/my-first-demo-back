package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收游标编解码（design D4）：可逆、不带填充、非法输入按字段拒绝。 */
class PostCursorCodecTest {

    @Test
    @DisplayName("编码后可解码回发布时间与标识，且不是可读拼接串")
    void roundTripsPublishedAtAndId() {
        PostCursor cursor =
                new PostCursor(
                        Instant.parse("2026-01-01T00:05:06.789Z"), 1_900_000_000_000_000_001L);

        String encoded = PostCursorCodec.encode(cursor);

        assertThat(encoded).doesNotContain("=").doesNotContain(":").doesNotContain("2026");
        assertThat(PostCursorCodec.decode(encoded)).isEqualTo(cursor);
    }

    @Test
    @DisplayName("非法 Base64、缺字段与非数字都按 cursor 字段拒绝")
    void rejectsMalformedCursor() {
        List<String> malformed =
                List.of(
                        "not a cursor",
                        base64("1700000000000"),
                        base64("abc:1"),
                        base64("1700000000000:x"));

        for (String raw : malformed) {
            assertThatThrownBy(() -> PostCursorCodec.decode(raw))
                    .as(raw)
                    .isInstanceOfSatisfying(
                            BusinessException.class,
                            rejected -> {
                                assertThat(rejected.errorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
                                assertThat(((FieldViolationPayload) rejected.data()).fields())
                                        .extracting(FieldViolation::field)
                                        .containsExactly("cursor");
                            });
        }
    }

    private static String base64(String raw) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
