package com.learn.app.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收请求 DTO 的字段约束口径，不经过 HTTP 层。 */
class PostRequestValidationTest {

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("title 去空白后为空或超过 200 字符都被拒")
    void rejectsInvalidTitle() {
        assertThat(invalidFields(create("   ", "body", null, List.of(), null))).contains("title");
        assertThat(invalidFields(create("x".repeat(201), "body", null, List.of(), null)))
                .contains("title");
        assertThat(invalidFields(create("ok", "body", null, List.of(), null))).isEmpty();
    }

    @Test
    @DisplayName("content 超过 50000 字符被拒")
    void rejectsOverlongContent() {
        assertThat(invalidFields(create("title", "x".repeat(50_001), null, List.of(), null)))
                .containsExactly("content");
        assertThat(invalidFields(create("title", "x", null, List.of(), null))).isEmpty();
    }

    @Test
    @DisplayName("coverImage 只接受 http(s) 绝对地址，可为空")
    void rejectsNonHttpCoverImage() {
        List<String> rejected =
                List.of("/relative.png", "data:image/png;base64,AAAA", "javascript:alert(1)");
        for (String bad : rejected) {
            assertThat(invalidFields(create("title", "body", bad, List.of(), null)))
                    .containsExactly("coverImage");
        }
        assertThat(
                        invalidFields(
                                create(
                                        "title",
                                        "body",
                                        "https://cdn.example.com/a.png",
                                        List.of(),
                                        null)))
                .isEmpty();
    }

    @Test
    @DisplayName("tags 最多 8 项，每项必须是 kebab-case")
    void rejectsInvalidTags() {
        List<String> nine = List.of("t-1", "t-2", "t-3", "t-4", "t-5", "t-6", "t-7", "t-8", "t-9");

        assertThat(invalidFields(create("title", "body", null, nine, null))).contains("tags");
        assertThat(invalidFields(create("title", "body", null, List.of("Food_Trip"), null)))
                .contains("tags");
        assertThat(invalidFields(create("title", "body", null, List.of("food-trip", "city"), null)))
                .isEmpty();
    }

    @Test
    @DisplayName("status 只接受 draft 与 published")
    void rejectsUnknownStatus() {
        assertThat(invalidFields(create("title", "body", null, List.of(), "archived")))
                .contains("status");
        assertThat(invalidFields(create("title", "body", null, List.of(), "published"))).isEmpty();
    }

    @Test
    @DisplayName("更新请求：全字段省略时判定为空补丁")
    void detectsEmptyPatch() {
        PostUpdateRequest empty = new PostUpdateRequest();
        assertThat(empty.hasNoRecognizedField()).isTrue();

        PostUpdateRequest withTitle = new PostUpdateRequest();
        withTitle.setTitle("new");
        assertThat(withTitle.hasNoRecognizedField()).isFalse();

        PostUpdateRequest clearingTags = new PostUpdateRequest();
        clearingTags.setTags(List.of());
        assertThat(clearingTags.hasNoRecognizedField()).isFalse();
        assertThat(clearingTags.isPresent("tags")).isTrue();

        PostUpdateRequest clearingCover = new PostUpdateRequest();
        clearingCover.setCoverImage(null);
        assertThat(clearingCover.isPresent("coverImage")).isTrue();
    }

    @Test
    @DisplayName("更新请求：title 若提交则不能是空白")
    void rejectsBlankTitleOnUpdate() {
        PostUpdateRequest request = new PostUpdateRequest();
        request.setTitle("   ");

        assertThat(invalidFields(request)).contains("title");
    }

    @Test
    @DisplayName("投票 type 只接受 up 与 down，且不能为空")
    void rejectsUnknownVoteType() {
        assertThat(invalidFields(new VoteRequest("like"))).containsExactly("type");
        assertThat(invalidFields(new VoteRequest(""))).containsExactly("type");
        assertThat(invalidFields(new VoteRequest(null))).containsExactly("type");
        assertThat(invalidFields(new VoteRequest("up"))).isEmpty();
        assertThat(invalidFields(new VoteRequest("down"))).isEmpty();
    }

    @Test
    @DisplayName("评论 content 不能为空白或超过 2000 字符，parentCommentId 只接受数字")
    void rejectsInvalidComment() {
        assertThat(invalidFields(new CommentCreateRequest("   ", null))).containsExactly("content");
        assertThat(invalidFields(new CommentCreateRequest("x".repeat(2001), null)))
                .containsExactly("content");
        assertThat(invalidFields(new CommentCreateRequest("ok", "abc")))
                .containsExactly("parentCommentId");
        assertThat(invalidFields(new CommentCreateRequest("ok", "8901234567890123456"))).isEmpty();
        assertThat(invalidFields(new CommentCreateRequest("ok", null))).isEmpty();
    }

    private Set<String> invalidFields(Object request) {
        return VALIDATOR.validate(request).stream()
                .map(violation -> componentName(violation.getPropertyPath().toString()))
                .collect(Collectors.toSet());
    }

    /** 容器元素约束的路径是 {@code tags[0].<list element>}，与 HTTP 出口一样归一成组件名。 */
    private String componentName(String path) {
        int bracket = path.indexOf('[');
        return bracket < 0 ? path : path.substring(0, bracket);
    }

    private PostCreateRequest create(
            String title, String content, String coverImage, List<String> tags, String status) {
        return new PostCreateRequest(title, content, coverImage, tags, status);
    }
}
