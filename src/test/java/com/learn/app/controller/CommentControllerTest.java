package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.auth.security.AuthCookies;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthUserFixtures;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 验收 {@code /api/posts/{id}/comments} 与 {@code /api/comments/{id}}：状态码矩阵、分页口径、 已删除占位与可见性沿袭。
 *
 * <p>评论 {@code created_at} 由数据库写入，固定 {@link Clock} 只约束删除时间；因此「最新在前」断言用标识序列，
 * 不依赖毫秒精度。真库在整个测试类内共享，每个用例都用自己的账号与自己的帖子。
 */
@SpringBootTest
@AutoConfigureMockMvc
class CommentControllerTest {

    private static final String PASSWORD = "password123";
    private static final Instant USER_CREATED_AT = Instant.parse("2025-12-01T00:00:00Z");
    private static final AtomicInteger USER_IDS = new AtomicInteger(9700);

    /** 固定当前时间，保证删除时间与响应形状稳定。 */
    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-01-01T00:00:00.123Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;
    @Autowired private TokenService tokens;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("发表顶层评论：200，数据恰 9 键，父为空且未删除")
    void createsTopLevelComment() throws Exception {
        Account author = account();
        Account reader = account();
        String postId = createPost(author, "发表评论", "published");

        MvcResult result = comment(postId, "写得很清楚", null, reader);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        JsonNode data = body.get("data");
        assertThat(body.get("code").asInt()).isZero();
        assertThat(keys(data))
                .containsExactlyInAnyOrder(
                        "id",
                        "parentCommentId",
                        "authorId",
                        "authorName",
                        "content",
                        "createdAt",
                        "deleted",
                        "replyCount",
                        "replies");
        assertThat(data.get("parentCommentId").isNull()).isTrue();
        assertThat(data.get("deleted").asBoolean()).isFalse();
        assertThat(data.get("authorId").asText()).isEqualTo(reader.userId());
        assertThat(data.get("authorName").asText()).isEqualTo("用户" + reader.userId());
        assertThat(data.get("content").asText()).isEqualTo("写得很清楚");
        assertThat(data.get("createdAt").asText())
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
        assertThat(data.get("replyCount").asLong()).isZero();
        assertThat(data.get("replies")).isEmpty();
    }

    @Test
    @DisplayName("正文原样存储：首尾空格与换行都保留")
    void keepsContentVerbatim() throws Exception {
        Account author = account();
        String postId = createPost(author, "原样存储", "published");
        String verbatim = "  第一行\n第二行  ";

        MvcResult result = comment(postId, verbatim, null, author);

        assertThat(
                        mapper.readTree(result.getResponse().getContentAsString())
                                .at("/data/content")
                                .asText())
                .isEqualTo(verbatim);
    }

    @Test
    @DisplayName("回复顶层评论：父标识回传，父评论的回复数增加")
    void repliesToTopLevelComment() throws Exception {
        Account author = account();
        String postId = createPost(author, "回复", "published");
        JsonNode root = data(comment(postId, "顶层", null, author));
        String rootId = root.get("id").asText();

        JsonNode reply = data(comment(postId, "我也这么想", rootId, account()));

        assertThat(reply.get("parentCommentId").asText()).isEqualTo(rootId);
        JsonNode first = listComments(postId, "", null).get("items").get(0);
        assertThat(first.get("replyCount").asLong()).isEqualTo(1);
        assertThat(first.get("replies").get(0).get("content").asText()).isEqualTo("我也这么想");
    }

    @Test
    @DisplayName("正文为空或仅含空白：400，字段指向 content")
    void rejectsBlankContent() throws Exception {
        Account author = account();
        String postId = createPost(author, "空正文", "published");

        for (String blank : List.of("", "   ")) {
            MvcResult result = comment(postId, blank, null, author);
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
            assertThat(body.get("code").asInt()).isEqualTo(40000);
            assertThat(body.at("/data/fields/0/field").asText()).isEqualTo("content");
        }
    }

    @Test
    @DisplayName("正文超过 2000 字符：400，字段指向 content")
    void rejectsOverlongContent() throws Exception {
        Account author = account();
        String postId = createPost(author, "超长正文", "published");

        MvcResult result = comment(postId, "x".repeat(2001), null, author);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(
                        mapper.readTree(result.getResponse().getContentAsString())
                                .at("/data/fields/0/field")
                                .asText())
                .isEqualTo("content");
    }

    @Test
    @DisplayName("父评论指向回复、跨帖子或已删除：400，字段指向 parentCommentId")
    void rejectsInvalidParents() throws Exception {
        Account author = account();
        String postId = createPost(author, "父评论校验", "published");
        String otherPostId = createPost(author, "另一篇", "published");
        String rootId = data(comment(postId, "顶层", null, author)).get("id").asText();
        String replyId = data(comment(postId, "回复", rootId, author)).get("id").asText();
        String foreignId = data(comment(otherPostId, "别处的顶层", null, author)).get("id").asText();

        String deletedRootId = data(comment(postId, "将被删除", null, author)).get("id").asText();
        deleteComment(deletedRootId, author);

        for (String parentId : List.of(replyId, foreignId, deletedRootId, "987654321")) {
            MvcResult result = comment(postId, "非法父评论", parentId, author);
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
            assertThat(body.get("code").asInt()).isEqualTo(40000);
            assertThat(body.at("/data/fields/0/field").asText()).isEqualTo("parentCommentId");
        }
    }

    @Test
    @DisplayName("未登录发表：401")
    void anonymousCreateIs401() throws Exception {
        Account author = account();
        String postId = createPost(author, "未登录", "published");

        MvcResult result = comment(postId, "匿名评论", null, null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
    }

    @Test
    @DisplayName("参数校验优先于鉴权：无凭证且正文为空返回 400")
    void validationBeforeAuthentication() throws Exception {
        Account author = account();
        String postId = createPost(author, "校验优先", "published");

        MvcResult result = comment(postId, "", null, null);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40000");
    }

    @Test
    @DisplayName("作者删除自己的评论：200 且 data 为 null，再读已消失")
    void deletesOwnComment() throws Exception {
        Account author = account();
        String postId = createPost(author, "删除评论", "published");
        String commentId = data(comment(postId, "我的评论", null, author)).get("id").asText();

        MvcResult result = deleteComment(commentId, author);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(mapper.readTree(result.getResponse().getContentAsString()).get("data").isNull())
                .isTrue();
        assertThat(listComments(postId, "", null).get("total").asLong()).isZero();
    }

    @Test
    @DisplayName("非作者删除：403 / 40302，评论仍可读")
    void deleteByOtherIsForbidden() throws Exception {
        Account author = account();
        String postId = createPost(author, "越权删除", "published");
        String commentId = data(comment(postId, "别人的评论", null, author)).get("id").asText();

        MvcResult result = deleteComment(commentId, account());

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40302");
        assertThat(listComments(postId, "", null).get("total").asLong()).isEqualTo(1);
    }

    @Test
    @DisplayName("重复删除与不存在同形：都是 404")
    void repeatDeleteAndUnknownAreNotFound() throws Exception {
        Account author = account();
        String postId = createPost(author, "重复删除", "published");
        String commentId = data(comment(postId, "会删两次", null, author)).get("id").asText();
        deleteComment(commentId, author);

        MvcResult repeated = deleteComment(commentId, author);
        MvcResult missing = deleteComment("987654321", author);

        assertThat(repeated.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(repeated.getResponse().getContentAsString())
                .isEqualTo(missing.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("匿名可读评论列表")
    void anonymousCanRead() throws Exception {
        Account author = account();
        String postId = createPost(author, "匿名可读", "published");
        comment(postId, "一条评论", null, author);

        MvcResult result = perform(get("/api/posts/" + postId + "/comments"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(
                        mapper.readTree(result.getResponse().getContentAsString())
                                .at("/data/total")
                                .asLong())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("评论列表默认每页 20 条，总数是顶层评论数")
    void defaultsToTwentyPerPage() throws Exception {
        Account author = account();
        String postId = createPost(author, "默认分页", "published");
        for (int index = 0; index < 25; index++) {
            comment(postId, "评论" + index, null, author);
        }

        JsonNode data = listComments(postId, "", null);

        assertThat(data.get("page").asInt()).isEqualTo(1);
        assertThat(data.get("size").asInt()).isEqualTo(20);
        assertThat(data.get("total").asLong()).isEqualTo(25);
        assertThat(data.get("items").size()).isEqualTo(20);
    }

    @Test
    @DisplayName("最新在前：后发布的顶层评论排在前面")
    void newestFirst() throws Exception {
        Account author = account();
        String postId = createPost(author, "最新在前", "published");
        String earlier = data(comment(postId, "先发", null, author)).get("id").asText();
        String later = data(comment(postId, "后发", null, author)).get("id").asText();

        JsonNode items = listComments(postId, "", null).get("items");

        assertThat(items.get(0).get("id").asText()).isEqualTo(later);
        assertThat(items.get(1).get("id").asText()).isEqualTo(earlier);
    }

    @Test
    @DisplayName("回复内联并按发表时间正序，replyCount 等于回复数")
    void repliesAreInlinedAscending() throws Exception {
        Account author = account();
        String postId = createPost(author, "回复内联", "published");
        String rootId = data(comment(postId, "顶层", null, author)).get("id").asText();
        String firstReply = data(comment(postId, "第一条回复", rootId, author)).get("id").asText();
        String secondReply = data(comment(postId, "第二条回复", rootId, author)).get("id").asText();

        JsonNode root = listComments(postId, "", null).get("items").get(0);

        assertThat(root.get("replyCount").asLong()).isEqualTo(2);
        assertThat(ids(root.get("replies"))).containsExactly(firstReply, secondReply);
    }

    @Test
    @DisplayName("超大页码：偏移不因整型溢出退回第一页")
    void hugePageDoesNotWrapToFirstPage() throws Exception {
        Account author = account();
        String postId = createPost(author, "超大页码", "published");
        comment(postId, "唯一一条", null, author);

        MvcResult result =
                perform(get("/api/posts/" + postId + "/comments?page=107374184&size=20"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = mapper.readTree(result.getResponse().getContentAsString()).get("data");
        assertThat(data.get("items")).isEmpty();
        assertThat(data.get("total").asLong()).isEqualTo(1);
    }

    @Test
    @DisplayName("分页参数越界：page=0 或 size=101 都是 400")
    void rejectsOutOfRangePagination() throws Exception {
        Account author = account();
        String postId = createPost(author, "分页越界", "published");

        MvcResult zeroPage = perform(get("/api/posts/" + postId + "/comments?page=0"), null);
        MvcResult bigSize = perform(get("/api/posts/" + postId + "/comments?size=101"), null);

        assertThat(zeroPage.getResponse().getStatus()).isEqualTo(400);
        assertThat(
                        mapper.readTree(zeroPage.getResponse().getContentAsString())
                                .at("/data/fields/0/field")
                                .asText())
                .isEqualTo("page");
        assertThat(bigSize.getResponse().getStatus()).isEqualTo(400);
        assertThat(
                        mapper.readTree(bigSize.getResponse().getContentAsString())
                                .at("/data/fields/0/field")
                                .asText())
                .isEqualTo("size");
    }

    @Test
    @DisplayName("上限内的每页条数 size=100 被接受")
    void acceptsSizeUpToHundred() throws Exception {
        Account author = account();
        String postId = createPost(author, "上限内", "published");

        MvcResult result = perform(get("/api/posts/" + postId + "/comments?size=100"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(
                        mapper.readTree(result.getResponse().getContentAsString())
                                .at("/data/size")
                                .asInt())
                .isEqualTo(100);
    }

    @Test
    @DisplayName("有回复的已删除评论保留占位，正文与作者不下发")
    void deletedRootWithRepliesKeepsPlaceholder() throws Exception {
        Account author = account();
        String postId = createPost(author, "占位", "published");
        String rootId = data(comment(postId, "会被删除", null, author)).get("id").asText();
        comment(postId, "回复一", rootId, author);
        comment(postId, "回复二", rootId, author);
        deleteComment(rootId, author);

        JsonNode items = listComments(postId, "", null).get("items");

        assertThat(items.size()).isEqualTo(1);
        JsonNode placeholder = items.get(0);
        assertThat(placeholder.get("deleted").asBoolean()).isTrue();
        assertThat(placeholder.get("content").isNull()).isTrue();
        assertThat(placeholder.get("authorId").isNull()).isTrue();
        assertThat(placeholder.get("authorName").isNull()).isTrue();
        assertThat(placeholder.get("replies").size()).isEqualTo(2);
    }

    @Test
    @DisplayName("无回复的已删除评论不出现，也不计入总数")
    void deletedRootWithoutRepliesDisappears() throws Exception {
        Account author = account();
        String postId = createPost(author, "无回复占位", "published");
        comment(postId, "留下的", null, author);
        String removed = data(comment(postId, "会被删除", null, author)).get("id").asText();
        deleteComment(removed, author);

        JsonNode data = listComments(postId, "", null);

        assertThat(data.get("total").asLong()).isEqualTo(1);
        assertThat(data.get("items").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("他人草稿与已删除帖子的评论列表：404，与不存在同形")
    void draftAndDeletedPostListsAre404() throws Exception {
        Account author = account();
        String draftId = createPost(author, "草稿", "draft");
        String deletedId = createPost(author, "会被删除", "published");
        deleteCommentlessPost(deletedId, author);

        MvcResult draft = perform(get("/api/posts/" + draftId + "/comments"), null);
        MvcResult missing = perform(get("/api/posts/999999999/comments"), null);
        MvcResult deleted = perform(get("/api/posts/" + deletedId + "/comments"), null);

        assertThat(draft.getResponse().getStatus()).isEqualTo(404);
        assertThat(draft.getResponse().getContentAsString())
                .isEqualTo(missing.getResponse().getContentAsString());
        assertThat(deleted.getResponse().getStatus()).isEqualTo(404);
        assertThat(deleted.getResponse().getContentAsString()).contains("\"code\":40400");
    }

    @Test
    @DisplayName("作者对自己的草稿发表评论：400 / 40001")
    void commentingOnOwnDraftIsRejected() throws Exception {
        Account author = account();
        String draftId = createPost(author, "草稿评论", "draft");

        MvcResult result = comment(draftId, "给草稿留言", null, author);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40001");
    }

    private JsonNode data(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private JsonNode listComments(String postId, String query, Account account) throws Exception {
        return data(perform(get("/api/posts/" + postId + "/comments" + query), account));
    }

    private MvcResult comment(String postId, String content, String parentId, Account account)
            throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("content", content);
        if (parentId != null) {
            payload.put("parentCommentId", parentId);
        }
        return perform(
                jsonPost("/api/posts/" + postId + "/comments", mapper.writeValueAsString(payload)),
                account);
    }

    private MvcResult deleteComment(String commentId, Account account) throws Exception {
        return perform(delete("/api/comments/" + commentId), account);
    }

    private void deleteCommentlessPost(String postId, Account account) throws Exception {
        assertThat(perform(delete("/api/posts/" + postId), account).getResponse().getStatus())
                .isEqualTo(200);
    }

    private static List<String> ids(JsonNode array) {
        List<String> ids = new ArrayList<>();
        array.forEach(node -> ids.add(node.get("id").asText()));
        return ids;
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private record Account(String token, String userId) {}

    /** 造一个 ACTIVE 账号并签发 access token；创建时间早于签发时刻，避免被改密判定拦截。 */
    private Account account() {
        int id = USER_IDS.incrementAndGet();
        AuthUser user =
                AuthUserFixtures.user(
                        String.valueOf(id),
                        "comments-" + id + "@example.com",
                        passwords.hash(PASSWORD),
                        UserStatus.ACTIVE,
                        USER_CREATED_AT);
        users.save(user);
        return new Account(tokens.issue(user.id()), user.id());
    }

    private String createPost(Account author, String title, String status) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("content", "正文");
        payload.put("tags", List.of());
        if (status != null) {
            payload.put("status", status);
        }

        MvcResult result =
                perform(
                        post("/api/posts")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(payload)),
                        author);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return mapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asText();
    }

    private MockHttpServletRequestBuilder jsonPost(String path, String rawJson) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(rawJson);
    }

    private MvcResult perform(MockHttpServletRequestBuilder builder, Account account)
            throws Exception {
        if (account != null) {
            builder.cookie(new Cookie(AuthCookies.ACCESS_NAME, account.token()));
        }
        return mockMvc.perform(builder).andReturn();
    }
}
