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
 * 验收 {@code /api/posts/{id}/interactions}、{@code /vote}、{@code /collect} 与 {@code
 * /api/me/collections}： 状态码矩阵、统一信封与「写端点回传快照」的一致性。
 *
 * <p>真库在整个测试类内共享（{@code DatabaseResetExtension} 只在类开始前重建一次），所以每个用例都用自己的账号与 自己的帖子，断言只针对本用例创建的标识。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostInteractionControllerTest {

    private static final String PASSWORD = "password123";
    private static final Instant USER_CREATED_AT = Instant.parse("2025-12-01T00:00:00Z");
    private static final AtomicInteger USER_IDS = new AtomicInteger(9600);

    /** 固定当前时间，保证时间戳与排序断言稳定。 */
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
    @DisplayName("匿名读取快照：200，恰 5 键，个人状态为空")
    void anonymousSnapshot() throws Exception {
        Account author = account();
        String postId = createPost(author, "匿名快照", "published");

        MvcResult result = perform(get("/api/posts/" + postId + "/interactions"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        JsonNode data = body.get("data");
        assertThat(body.get("code").asInt()).isZero();
        assertThat(keys(data))
                .containsExactlyInAnyOrder(
                        "upCount", "downCount", "collectCount", "userVote", "userCollected");
        assertThat(data.get("upCount").asLong()).isZero();
        assertThat(data.get("downCount").asLong()).isZero();
        assertThat(data.get("collectCount").asLong()).isZero();
        assertThat(data.get("userVote").isNull()).isTrue();
        assertThat(data.get("userCollected").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("坏凭证按匿名处理：200 而不是 401")
    void brokenCredentialIsAnonymous() throws Exception {
        Account author = account();
        String postId = createPost(author, "坏凭证", "published");

        MvcResult result =
                mockMvc.perform(
                                get("/api/posts/" + postId + "/interactions")
                                        .cookie(new Cookie(AuthCookies.ACCESS_NAME, "garbage")))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(
                        mapper.readTree(result.getResponse().getContentAsString())
                                .at("/data/userVote")
                                .isNull())
                .isTrue();
    }

    @Test
    @DisplayName("快照带出调用方自己的票与收藏状态")
    void snapshotIncludesOwnState() throws Exception {
        Account author = account();
        Account viewer = account();
        String postId = createPost(author, "个人状态", "published");
        vote(postId, "up", viewer);
        collect(postId, viewer);

        JsonNode data =
                mapper.readTree(body(get("/api/posts/" + postId + "/interactions"), viewer))
                        .get("data");

        assertThat(data.get("upCount").asLong()).isEqualTo(1);
        assertThat(data.get("collectCount").asLong()).isEqualTo(1);
        assertThat(data.get("userVote").asText()).isEqualTo("up");
        assertThat(data.get("userCollected").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("已删除帖子的快照 404，与不存在的标识同形")
    void deletedPostSnapshotIs404() throws Exception {
        Account author = account();
        String postId = createPost(author, "会删除", "published");
        assertThat(perform(delete("/api/posts/" + postId), author).getResponse().getStatus())
                .isEqualTo(200);

        MvcResult deleted = perform(get("/api/posts/" + postId + "/interactions"), null);
        MvcResult missing = perform(get("/api/posts/999999999/interactions"), null);

        assertThat(deleted.getResponse().getStatus()).isEqualTo(404);
        assertThat(deleted.getResponse().getContentAsString()).contains("\"code\":40400");
        assertThat(deleted.getResponse().getContentAsString())
                .isEqualTo(missing.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("他人草稿的快照 404；作者本人草稿可读")
    void draftSnapshotFollowsDetailVisibility() throws Exception {
        Account author = account();
        Account stranger = account();
        String postId = createPost(author, "草稿", null);

        assertThat(
                        perform(get("/api/posts/" + postId + "/interactions"), stranger)
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);

        MvcResult own = perform(get("/api/posts/" + postId + "/interactions"), author);
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        assertThat(
                        mapper.readTree(own.getResponse().getContentAsString())
                                .at("/data/upCount")
                                .asLong())
                .isZero();
    }

    @Test
    @DisplayName("投票：首次建立、再次取消，响应带出完整的收藏字段")
    void voteToggles() throws Exception {
        Account author = account();
        Account voter = account();
        String postId = createPost(author, "投票切换", "published");
        collect(postId, voter);

        JsonNode first =
                mapper.readTree(vote(postId, "up", voter).getResponse().getContentAsString());
        assertThat(first.get("code").asInt()).isZero();
        assertThat(first.at("/data/userVote").asText()).isEqualTo("up");
        assertThat(first.at("/data/upCount").asLong()).isEqualTo(1);
        assertThat(first.at("/data/userCollected").asBoolean()).isTrue();

        JsonNode second =
                mapper.readTree(vote(postId, "up", voter).getResponse().getContentAsString());
        assertThat(second.at("/data/userVote").isNull()).isTrue();
        assertThat(second.at("/data/upCount").asLong()).isZero();
        assertThat(second.at("/data/userCollected").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("投票无凭证 401 且不落库")
    void voteWithoutCredentialIs401() throws Exception {
        Account author = account();
        String postId = createPost(author, "匿名投票", "published");

        MvcResult result = vote(postId, "up", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
        assertThat(
                        mapper.readTree(body(get("/api/posts/" + postId + "/interactions"), null))
                                .at("/data/upCount")
                                .asLong())
                .isZero();
    }

    @Test
    @DisplayName("投票取值非法或缺失返回 400 且字段为 type，先于鉴权")
    void voteRejectsInvalidType() throws Exception {
        Account author = account();
        String postId = createPost(author, "非法取值", "published");

        for (String rawJson : List.of("{\"type\":\"like\"}", "{}")) {
            MvcResult result = perform(jsonPost("/api/posts/" + postId + "/vote", rawJson), null);

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(result.getResponse().getContentAsString()).contains("\"code\":40000");
            assertThat(result.getResponse().getContentAsString()).contains("\"field\":\"type\"");
        }
    }

    @Test
    @DisplayName("投票的帖子可见性：他人草稿与已删 404，本人草稿 40001")
    void voteVisibility() throws Exception {
        Account author = account();
        Account stranger = account();
        String draft = createPost(author, "草稿", null);

        assertThat(vote(draft, "up", stranger).getResponse().getStatus()).isEqualTo(404);
        assertThat(vote(draft, "up", author).getResponse().getContentAsString())
                .contains("\"code\":40001");

        String deleted = createPost(author, "会删除", "published");
        assertThat(perform(delete("/api/posts/" + deleted), author).getResponse().getStatus())
                .isEqualTo(200);
        assertThat(vote(deleted, "up", stranger).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("收藏：首次建立、再次取消，响应带出完整的投票字段")
    void collectToggles() throws Exception {
        Account author = account();
        Account collector = account();
        String postId = createPost(author, "收藏切换", "published");
        vote(postId, "down", collector);

        JsonNode first =
                mapper.readTree(collect(postId, collector).getResponse().getContentAsString());
        assertThat(first.at("/data/userCollected").asBoolean()).isTrue();
        assertThat(first.at("/data/collectCount").asLong()).isEqualTo(1);
        assertThat(first.at("/data/userVote").asText()).isEqualTo("down");

        JsonNode second =
                mapper.readTree(collect(postId, collector).getResponse().getContentAsString());
        assertThat(second.at("/data/userCollected").asBoolean()).isFalse();
        assertThat(second.at("/data/collectCount").asLong()).isZero();
    }

    @Test
    @DisplayName("收藏无凭证 401 且不落库")
    void collectWithoutCredentialIs401() throws Exception {
        Account author = account();
        String postId = createPost(author, "匿名收藏", "published");

        MvcResult result = collect(postId, null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
        assertThat(
                        mapper.readTree(body(get("/api/posts/" + postId + "/interactions"), null))
                                .at("/data/collectCount")
                                .asLong())
                .isZero();
    }

    @Test
    @DisplayName("收藏的帖子可见性：他人草稿 404，本人草稿 40001")
    void collectVisibility() throws Exception {
        Account author = account();
        Account stranger = account();
        String draft = createPost(author, "草稿", null);

        assertThat(collect(draft, stranger).getResponse().getStatus()).isEqualTo(404);
        assertThat(collect(draft, author).getResponse().getContentAsString())
                .contains("\"code\":40001");
    }

    @Test
    @DisplayName("我的收藏未登录返回 401")
    void myCollectionsRequiresCredential() throws Exception {
        MvcResult result = perform(get("/api/me/collections"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
    }

    @Test
    @DisplayName("我的收藏只按凭证取：带他人账号标识仍返回本人收藏")
    void myCollectionsIgnoresForeignAccountParameter() throws Exception {
        Account mine = account();
        Account other = account();
        String minePost = createPost(mine, "我的收藏", "published");
        String otherPost = createPost(other, "他人的收藏", "published");
        collect(minePost, mine);
        collect(otherPost, other);

        JsonNode data =
                mapper.readTree(
                                body(
                                        get("/api/me/collections").param("userId", other.userId()),
                                        mine))
                        .get("data");

        assertThat(data.get("total").asLong()).isEqualTo(1);
        assertThat(data.get("items")).hasSize(1);
        assertThat(data.get("items").get(0).get("id").asText()).isEqualTo(minePost);
    }

    @Test
    @DisplayName("我的收藏默认每页 20 条")
    void myCollectionsDefaultsToTwentyPerPage() throws Exception {
        Account collector = account();
        for (int index = 0; index < 21; index++) {
            collect(createPost(collector, "收藏" + index, "published"), collector);
        }

        JsonNode data = mapper.readTree(body(get("/api/me/collections"), collector)).get("data");

        assertThat(data.get("page").asInt()).isEqualTo(1);
        assertThat(data.get("size").asInt()).isEqualTo(20);
        assertThat(data.get("total").asLong()).isEqualTo(21);
        assertThat(data.get("items")).hasSize(20);
        assertThat(data.get("nextCursor").isNull()).isTrue();
        assertThat(data.get("hasMore").asBoolean()).isTrue();
        assertThat(keys(data.get("items").get(0)))
                .containsExactlyInAnyOrder(
                        "id",
                        "title",
                        "coverImage",
                        "tags",
                        "authorId",
                        "publishedAt",
                        "commentCount",
                        "upCount",
                        "collectCount");
    }

    @Test
    @DisplayName("我的收藏分页上限为 100")
    void myCollectionsAcceptsSizeUpToHundred() throws Exception {
        Account collector = account();
        collect(createPost(collector, "收藏上限", "published"), collector);

        MvcResult accepted = perform(get("/api/me/collections").param("size", "100"), collector);
        MvcResult rejected = perform(get("/api/me/collections").param("size", "101"), collector);

        assertThat(accepted.getResponse().getStatus()).isEqualTo(200);
        assertThat(
                        mapper.readTree(accepted.getResponse().getContentAsString())
                                .at("/data/size")
                                .asInt())
                .isEqualTo(100);
        assertThat(rejected.getResponse().getStatus()).isEqualTo(400);
        assertThat(rejected.getResponse().getContentAsString())
                .contains("\"code\":40000")
                .contains("\"field\":\"size\"");
    }

    @Test
    @DisplayName("投票响应与紧随的快照逐字相同，收藏字段不变")
    void voteResponseMatchesFollowingSnapshot() throws Exception {
        Account author = account();
        Account voter = account();
        String postId = createPost(author, "投票一致", "published");
        collect(postId, voter);

        JsonNode voteData =
                mapper.readTree(vote(postId, "up", voter).getResponse().getContentAsString())
                        .get("data");
        JsonNode readData =
                mapper.readTree(body(get("/api/posts/" + postId + "/interactions"), voter))
                        .get("data");

        assertThat(voteData).isEqualTo(readData);
        assertThat(voteData.get("userCollected").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("收藏响应与紧随的快照逐字相同，投票字段不变")
    void collectResponseMatchesFollowingSnapshot() throws Exception {
        Account author = account();
        Account collector = account();
        String postId = createPost(author, "收藏一致", "published");
        vote(postId, "down", collector);

        JsonNode collectData =
                mapper.readTree(collect(postId, collector).getResponse().getContentAsString())
                        .get("data");
        JsonNode readData =
                mapper.readTree(body(get("/api/posts/" + postId + "/interactions"), collector))
                        .get("data");

        assertThat(collectData).isEqualTo(readData);
        assertThat(collectData.get("userVote").asText()).isEqualTo("down");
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
                        "interactions-" + id + "@example.com",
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

    private MvcResult vote(String postId, String type, Account account) throws Exception {
        return perform(
                jsonPost("/api/posts/" + postId + "/vote", "{\"type\":\"" + type + "\"}"), account);
    }

    @Test
    @DisplayName("我的收藏超大页码：不因整型溢出退回第一页")
    void myCollectionsHugePageDoesNotWrapToFirstPage() throws Exception {
        Account collector = account();
        collect(createPost(collector, "收藏溢出", "published"), collector);

        JsonNode data =
                mapper.readTree(
                                body(
                                        get("/api/me/collections")
                                                .param("page", "107374184")
                                                .param("size", "20"),
                                        collector))
                        .get("data");

        assertThat(data.get("items")).isEmpty();
        assertThat(data.get("total").asLong()).isEqualTo(1);
    }

    private MvcResult collect(String postId, Account account) throws Exception {
        return perform(post("/api/posts/" + postId + "/collect"), account);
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

    private String body(MockHttpServletRequestBuilder builder, Account account) throws Exception {
        return perform(builder, account).getResponse().getContentAsString();
    }
}
