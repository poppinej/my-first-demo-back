package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.repository.PostCursor;
import com.learn.app.repository.PostCursorCodec;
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
 * 验收 {@code /api/posts}：状态码矩阵、统一信封与字段级错误顺序。
 *
 * <p>进程内存储是单例 bean，同一次上下文里的用例共享数据；列表断言一律带本用例独有的 tag， 避免用例之间互相污染。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostControllerTest {

    private static final String PASSWORD = "password123";
    private static final Instant USER_CREATED_AT = Instant.parse("2025-12-01T00:00:00Z");
    private static final AtomicInteger USER_IDS = new AtomicInteger(9200);
    private static final AtomicInteger TAGS = new AtomicInteger();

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

    private static String uniqueTag(String name) {
        return "t" + TAGS.incrementAndGet() + "-" + name;
    }

    @Test
    @DisplayName("GET /api/posts 无匹配数据时返回统一信封与空页")
    void listsEmptyPage() throws Exception {
        mockMvc.perform(get("/api/posts").param("tag", uniqueTag("empty")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.items", hasSize(0)))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(20));
    }

    @Test
    @DisplayName("写端点无凭证返回 401 且不落库")
    void writeWithoutCredentialIs401() throws Exception {
        String tag = uniqueTag("anon");

        MvcResult result = perform(jsonPost(payload("标题", tag, null)), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
        assertThat(listTotal(tag)).isZero();
    }

    @Test
    @DisplayName("参数校验先于鉴权：缺 title 且无凭证返回 400")
    void validationPrecedesAuth() throws Exception {
        MvcResult result = perform(jsonPost("{}"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40000");
        assertThat(result.getResponse().getContentAsString()).contains("\"field\":\"title\"");
    }

    @Test
    @DisplayName("锁定账号写操作返回 423，data 只有 retryAfterSeconds")
    void lockedAccountIs423() throws Exception {
        String tag = uniqueTag("locked");

        MvcResult result = perform(jsonPost(payload("标题", tag, null)), tokenFor(UserStatus.LOCKED));

        assertThat(result.getResponse().getStatus()).isEqualTo(423);
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("code").asInt()).isEqualTo(42300);
        Set<String> keys = new HashSet<>();
        body.get("data").fieldNames().forEachRemaining(keys::add);
        assertThat(keys).containsExactly("retryAfterSeconds");
        assertThat(listTotal(tag)).isZero();
    }

    @Test
    @DisplayName("未验证账号写操作返回 403 且 data 为 null")
    void unverifiedAccountIs403() throws Exception {
        MvcResult result =
                perform(
                        patch("/api/posts/1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"新标题\"}"),
                        tokenFor(UserStatus.EMAIL_UNVERIFIED));

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("code").asInt()).isEqualTo(40300);
        assertThat(body.get("data").isNull()).isTrue();
    }

    @Test
    @DisplayName("非作者编辑他人已发布帖子返回 40301 且内容不变")
    void nonAuthorPatchPublishedIs40301() throws Exception {
        String id = createPost(tokenFor(UserStatus.ACTIVE), "原标题", uniqueTag("owned"), "published");

        MvcResult result =
                perform(
                        patch("/api/posts/" + id)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"被篡改\"}"),
                        tokenFor(UserStatus.ACTIVE));

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40301");

        String detail = body(get("/api/posts/" + id));
        assertThat(detail).contains("\"title\":\"原标题\"").doesNotContain("被篡改");
    }

    @Test
    @DisplayName("非作者编辑他人草稿返回 404，与不存在的标识同形")
    void nonAuthorPatchDraftIs404() throws Exception {
        String id = createPost(tokenFor(UserStatus.ACTIVE), "草稿", uniqueTag("draft"), null);
        String otherToken = tokenFor(UserStatus.ACTIVE);

        MvcResult otherDraft =
                perform(
                        patch("/api/posts/" + id)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"被篡改\"}"),
                        otherToken);
        MvcResult missing =
                perform(
                        patch("/api/posts/999999999")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"被篡改\"}"),
                        otherToken);

        assertThat(otherDraft.getResponse().getStatus()).isEqualTo(404);
        assertThat(otherDraft.getResponse().getContentAsString()).contains("\"code\":40400");
        assertThat(otherDraft.getResponse().getContentAsString())
                .isEqualTo(missing.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("路径标识非数字返回 400，data.fields 含 id")
    void nonNumericIdIs400() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/posts/not-a-number")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40000");
        assertThat(result.getResponse().getContentAsString()).contains("\"field\":\"id\"");
    }

    @Test
    @DisplayName("集合端点上的 PUT 与 DELETE 返回 405")
    void collectionRejectsOtherMethods() throws Exception {
        for (MockHttpServletRequestBuilder builder :
                List.of(put("/api/posts"), delete("/api/posts"))) {
            MvcResult result = mockMvc.perform(builder).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(405);
            assertThat(result.getResponse().getContentAsString()).contains("\"code\":40500");
        }
    }

    @Test
    @DisplayName("写端点非 JSON 返回 415 且不落库")
    void nonJsonBodyIs415() throws Exception {
        String tag = uniqueTag("text");

        MvcResult result =
                perform(
                        post("/api/posts").contentType(MediaType.TEXT_PLAIN).content("title=hi"),
                        tokenFor(UserStatus.ACTIVE));

        assertThat(result.getResponse().getStatus()).isEqualTo(415);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":41500");
        assertThat(listTotal(tag)).isZero();
    }

    @Test
    @DisplayName("分页参数越界返回 400 并指出越界字段")
    void paginationBounds() throws Exception {
        for (String param : List.of("size=101", "size=0", "page=0")) {
            MvcResult result = mockMvc.perform(get("/api/posts?" + param)).andReturn();
            String body = result.getResponse().getContentAsString();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body).contains("\"code\":40000");
            assertThat(body)
                    .contains("\"field\":\"" + param.substring(0, param.indexOf('=')) + "\"");
        }
    }

    @Test
    @DisplayName("上限内的每页条数 size=100 被接受")
    void acceptsSizeUpToHundred() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/posts?size=100")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("code").asInt()).isZero();
        assertThat(body.at("/data/size").asInt()).isEqualTo(100);
    }

    @Test
    @DisplayName("sort 只接受 latest、upvotes、comments")
    void sortOnlyAcceptsKnownValues() throws Exception {
        MvcResult invalid = mockMvc.perform(get("/api/posts?sort=hot")).andReturn();

        assertThat(invalid.getResponse().getStatus()).isEqualTo(400);
        assertThat(invalid.getResponse().getContentAsString())
                .contains("\"code\":40000")
                .contains("\"field\":\"sort\"");

        for (String sort : List.of("latest", "upvotes", "comments")) {
            MvcResult accepted = mockMvc.perform(get("/api/posts").param("sort", sort)).andReturn();
            assertThat(accepted.getResponse().getStatus()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("cursor 与 page、计数排序互斥，非法游标均按 cursor 字段返回 400")
    void cursorMisuseIs400() throws Exception {
        String valid =
                PostCursorCodec.encode(new PostCursor(Instant.parse("2026-01-01T00:00:00Z"), 1L));
        List<MockHttpServletRequestBuilder> rejected =
                List.of(
                        get("/api/posts").param("page", "2").param("cursor", valid),
                        get("/api/posts").param("sort", "upvotes").param("cursor", valid),
                        get("/api/posts").param("cursor", "not-a-cursor"));

        for (MockHttpServletRequestBuilder builder : rejected) {
            MvcResult result = mockMvc.perform(builder).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(result.getResponse().getContentAsString())
                    .contains("\"code\":40000")
                    .contains("\"field\":\"cursor\"");
        }
    }

    @Test
    @DisplayName("分页 6 键：最新发布首页给游标、末尾页与计数排序为 null，hasMore 与末页一致")
    void pageCarriesCursorFields() throws Exception {
        String tag = uniqueTag("cursor-page");
        String token = tokenFor(UserStatus.ACTIVE);
        createPost(token, "旧", tag, "published");
        createPost(token, "新", tag, "published");

        JsonNode first =
                mapper.readTree(body(get("/api/posts").param("tag", tag).param("size", "1")))
                        .get("data");
        assertThat(first.get("hasMore").asBoolean()).isTrue();
        assertThat(first.get("nextCursor").isTextual()).isTrue();

        String cursor = first.get("nextCursor").asText();
        JsonNode second =
                mapper.readTree(
                                body(
                                        get("/api/posts")
                                                .param("tag", tag)
                                                .param("size", "1")
                                                .param("cursor", cursor)))
                        .get("data");
        assertThat(second.get("items")).hasSize(1);
        assertThat(second.get("items").get(0).get("id").asText())
                .isNotEqualTo(first.get("items").get(0).get("id").asText());
        assertThat(second.get("hasMore").asBoolean()).isFalse();
        assertThat(second.get("nextCursor").isNull()).isTrue();

        JsonNode counted =
                mapper.readTree(
                                body(
                                        get("/api/posts")
                                                .param("tag", tag)
                                                .param("size", "1")
                                                .param("sort", "upvotes")))
                        .get("data");
        assertThat(counted.get("hasMore").asBoolean()).isTrue();
        assertThat(counted.get("nextCursor").isNull()).isTrue();

        JsonNode offsetTail =
                mapper.readTree(
                                body(
                                        get("/api/posts")
                                                .param("tag", tag)
                                                .param("size", "1")
                                                .param("page", "2")))
                        .get("data");
        assertThat(offsetTail.get("hasMore").asBoolean()).isFalse();
        assertThat(offsetTail.get("nextCursor").isNull()).isTrue();
    }

    @Test
    @DisplayName("tag 查询参数格式非法返回 400 且字段为 tag")
    void invalidTagQueryIs400() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/posts").param("tag", "Not Kebab")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"field\":\"tag\"");
    }

    @Test
    @DisplayName("详情成功：信封恰 3 键，标识为字符串，时间以 Z 结尾且三位毫秒")
    void detailShape() throws Exception {
        String id = createPost(tokenFor(UserStatus.ACTIVE), "形状", uniqueTag("shape"), "published");

        JsonNode body = mapper.readTree(body(get("/api/posts/" + id)));
        JsonNode data = body.get("data");

        assertThat(keys(body)).containsExactlyInAnyOrder("code", "message", "data");
        assertThat(body.get("code").asInt()).isZero();
        assertThat(keys(data))
                .containsExactlyInAnyOrder(
                        "id",
                        "authorId",
                        "title",
                        "content",
                        "coverImage",
                        "tags",
                        "status",
                        "publishedAt",
                        "createdAt",
                        "updatedAt");
        assertThat(data.get("id").isTextual()).isTrue();
        assertThat(data.get("authorId").isTextual()).isTrue();
        for (String field : List.of("publishedAt", "createdAt", "updatedAt")) {
            assertThat(data.get(field).asText())
                    .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
        }
        assertThat(keys(data)).doesNotContain("source", "heatScore", "url", "version");
    }

    @Test
    @DisplayName("列表项恰 9 键且不含正文，计数为数字")
    void listShape() throws Exception {
        String tag = uniqueTag("list-shape");
        createPost(tokenFor(UserStatus.ACTIVE), "列表形状", tag, "published");

        JsonNode data = mapper.readTree(body(get("/api/posts").param("tag", tag))).get("data");

        assertThat(keys(data))
                .containsExactlyInAnyOrder(
                        "items", "page", "size", "total", "nextCursor", "hasMore");
        assertThat(data.get("nextCursor").isNull()).isTrue();
        assertThat(data.get("hasMore").asBoolean()).isFalse();
        JsonNode item = data.get("items").get(0);
        assertThat(keys(item))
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
        assertThat(item.get("id").isTextual()).isTrue();
        assertThat(item.get("authorId").isTextual()).isTrue();
        for (String count : List.of("commentCount", "upCount", "collectCount")) {
            assertThat(item.get(count).isNumber()).as(count).isTrue();
            assertThat(item.get(count).asLong()).isZero();
        }
        assertThat(keys(item)).doesNotContain("content");
    }

    @Test
    @DisplayName("多字段同时失败时按 title → content → coverImage → tags → status 排列")
    void fieldErrorsFollowDeclarationOrder() throws Exception {
        Map<String, Object> invalid = new LinkedHashMap<>();
        invalid.put("title", "   ");
        invalid.put("content", "");
        invalid.put("coverImage", "data:image/png;base64,AAAA");
        invalid.put("tags", List.of("a", "b", "c", "d", "e", "f", "g", "h", "i"));
        invalid.put("status", "archived");

        MvcResult result = perform(jsonPost(invalid), tokenFor(UserStatus.ACTIVE));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        JsonNode fields =
                mapper.readTree(result.getResponse().getContentAsString()).at("/data/fields");
        assertThat(fields).hasSize(5);
        assertThat(fields.findValuesAsText("field"))
                .containsExactly("title", "content", "coverImage", "tags", "status");
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private MockHttpServletRequestBuilder jsonPost(Object payload) throws Exception {
        return post("/api/posts")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(payload));
    }

    private MockHttpServletRequestBuilder jsonPost(String rawJson) {
        return post("/api/posts").contentType(MediaType.APPLICATION_JSON).content(rawJson);
    }

    private MvcResult perform(MockHttpServletRequestBuilder builder, String token)
            throws Exception {
        if (token != null) {
            builder.cookie(new Cookie("auth_token", token));
        }
        return mockMvc.perform(builder).andReturn();
    }

    private String body(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder).andReturn().getResponse().getContentAsString();
    }

    private String createPost(String token, String title, String tag, String status)
            throws Exception {
        MvcResult result = perform(jsonPost(payload(title, tag, status)), token);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return mapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asText();
    }

    private long listTotal(String tag) throws Exception {
        String body = body(get("/api/posts").param("tag", tag));
        return mapper.readTree(body).at("/data/total").asLong();
    }

    private static Map<String, Object> payload(String title, String tag, String status) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("content", "正文");
        payload.put("tags", List.of(tag));
        if (status != null) {
            payload.put("status", status);
        }
        return payload;
    }

    /** 造一个指定状态的账号并签发 access token；创建时间早于签发时刻，避免被改密判定拦截。 */
    private String tokenFor(UserStatus status) {
        int id = USER_IDS.incrementAndGet();
        AuthUser user =
                AuthUserFixtures.user(
                        String.valueOf(id),
                        "posts-" + id + "@example.com",
                        passwords.hash(PASSWORD),
                        status,
                        USER_CREATED_AT);
        users.save(user);
        return tokens.issue(user.id());
    }
}
