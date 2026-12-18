package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
 * 验收四个通知端点的状态码矩阵、统一信封、十一键形状与标读的幂等性。
 *
 * <p>真库在整个测试类内共享（{@code DatabaseResetExtension} 只在类开始前重建一次），所以每个用例都用自己的账号与自己的帖子， 断言只针对本用例创建的标识。
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationControllerTest {

    private static final String PASSWORD = "password123";
    private static final Instant USER_CREATED_AT = Instant.parse("2025-12-01T00:00:00Z");
    private static final AtomicInteger USER_IDS = new AtomicInteger(9800);

    /** 契约要求列表每项恰为十一键，不多不少。 */
    private static final Set<String> NOTIFICATION_KEYS =
            Set.of(
                    "id",
                    "type",
                    "read",
                    "readAt",
                    "createdAt",
                    "actorId",
                    "actorName",
                    "actorAvatar",
                    "postId",
                    "postTitle",
                    "commentId");

    /** 固定当前时间，保证时间戳断言稳定。 */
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
    @DisplayName("列表：200，每项恰十一键、时间倒序、未读无 readAt、展示名回退为「用户」加后六位")
    void listReturnsElevenKeysNewestFirst() throws Exception {
        Account author = account(UserStatus.ACTIVE);
        Account actor = account(UserStatus.ACTIVE);
        String postId = createPost(author, "通知列表");
        vote(postId, "up", actor);
        collect(postId, actor);

        JsonNode data = mapper.readTree(body(get("/api/notifications"), author)).get("data");

        assertThat(data.get("page").asInt()).isEqualTo(1);
        assertThat(data.get("size").asInt()).isEqualTo(20);
        assertThat(data.get("total").asLong()).isEqualTo(2);
        JsonNode items = data.get("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("type").asText()).isEqualTo("post_collect");
        assertThat(items.get(1).get("type").asText()).isEqualTo("post_vote");

        JsonNode first = items.get(0);
        assertThat(keys(first)).isEqualTo(NOTIFICATION_KEYS);
        assertThat(first.get("read").asBoolean()).isFalse();
        assertThat(first.get("readAt").isNull()).isTrue();
        // created_at 由数据库 CURRENT_TIMESTAMP(3) 默认值写入，只校验契约时间格式
        assertThat(first.get("createdAt").asText())
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
        assertThat(first.get("actorId").asText()).isEqualTo(actor.userId());
        assertThat(first.get("actorName").asText()).isEqualTo(fallbackName(actor.userId()));
        assertThat(first.get("actorAvatar").isNull()).isTrue();
        assertThat(first.get("postId").asText()).isEqualTo(postId);
        assertThat(first.get("postTitle").asText()).isEqualTo("通知列表");
        assertThat(first.get("commentId").isNull()).isTrue();
        assertThat(first.get("id").isTextual()).isTrue();
    }

    @Test
    @DisplayName("列表分页越界：size=51 与 page=0 都是 400，data.fields 指出字段")
    void listRejectsOutOfRangePaging() throws Exception {
        Account author = account(UserStatus.ACTIVE);

        MvcResult oversized = perform(get("/api/notifications").param("size", "51"), author);
        assertThat(oversized.getResponse().getStatus()).isEqualTo(400);
        JsonNode oversizedBody = mapper.readTree(oversized.getResponse().getContentAsString());
        assertThat(oversizedBody.get("code").asInt()).isEqualTo(40000);
        assertThat(fields(oversizedBody)).contains("size");

        MvcResult zeroPage = perform(get("/api/notifications").param("page", "0"), author);
        assertThat(zeroPage.getResponse().getStatus()).isEqualTo(400);
        JsonNode zeroPageBody = mapper.readTree(zeroPage.getResponse().getContentAsString());
        assertThat(zeroPageBody.get("code").asInt()).isEqualTo(40000);
        assertThat(fields(zeroPageBody)).contains("page");
    }

    @Test
    @DisplayName("未登录读取列表：401 与 40100")
    void listRequiresLogin() throws Exception {
        MvcResult result = perform(get("/api/notifications"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(mapper.readTree(result.getResponse().getContentAsString()).get("code").asInt())
                .isEqualTo(40100);
    }

    @Test
    @DisplayName("锁定账号读取列表：423 与 42300")
    void lockedAccountIsRejected() throws Exception {
        Account locked = account(UserStatus.LOCKED);

        MvcResult result = perform(get("/api/notifications"), locked);

        assertThat(result.getResponse().getStatus()).isEqualTo(423);
        assertThat(mapper.readTree(result.getResponse().getContentAsString()).get("code").asInt())
                .isEqualTo(42300);
    }

    @Test
    @DisplayName("未读计数与列表同源：三条未读计 3，全部标读后计 0 且重复调用 updatedCount 为 0")
    void unreadCountTracksReadAll() throws Exception {
        Account author = account(UserStatus.ACTIVE);
        Account actor = account(UserStatus.ACTIVE);
        String postId = createPost(author, "未读计数");
        vote(postId, "up", actor);
        collect(postId, actor);
        comment(postId, actor, "写得好");

        assertThat(unreadCount(author)).isEqualTo(3);

        JsonNode first =
                mapper.readTree(body(post("/api/notifications/read-all"), author)).get("data");
        assertThat(first.get("updatedCount").asInt()).isEqualTo(3);
        assertThat(unreadCount(author)).isZero();

        JsonNode second =
                mapper.readTree(body(post("/api/notifications/read-all"), author)).get("data");
        assertThat(second.get("updatedCount").asInt()).isZero();
    }

    @Test
    @DisplayName("单条标读：未读数减一、readAt 非空；重复调用 200 且计数与 readAt 不变")
    void markReadIsIdempotent() throws Exception {
        Account author = account(UserStatus.ACTIVE);
        Account actor = account(UserStatus.ACTIVE);
        String postId = createPost(author, "单条标读");
        vote(postId, "up", actor);
        String notificationId = firstItemId(author);

        MvcResult first = perform(patch("/api/notifications/" + notificationId + "/read"), author);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        JsonNode firstBody = mapper.readTree(first.getResponse().getContentAsString());
        assertThat(firstBody.get("code").asInt()).isZero();
        assertThat(firstBody.at("/data/unreadCount").asInt()).isZero();
        JsonNode readItem = firstItem(author);
        assertThat(readItem.get("read").asBoolean()).isTrue();
        assertThat(readItem.get("readAt").isNull()).isFalse();

        MvcResult again = perform(patch("/api/notifications/" + notificationId + "/read"), author);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        JsonNode againBody = mapper.readTree(again.getResponse().getContentAsString());
        assertThat(againBody.at("/data/unreadCount").asInt()).isZero();
        assertThat(firstItem(author).get("readAt").asText())
                .isEqualTo(readItem.get("readAt").asText());
    }

    @Test
    @DisplayName("标读他人的通知与不存在的标识同形 404，且不改他人已读状态")
    void markReadForeignOrUnknownIsNotFound() throws Exception {
        Account owner = account(UserStatus.ACTIVE);
        Account actor = account(UserStatus.ACTIVE);
        Account stranger = account(UserStatus.ACTIVE);
        String postId = createPost(owner, "归属");
        vote(postId, "up", actor);
        String notificationId = firstItemId(owner);

        MvcResult foreign =
                perform(patch("/api/notifications/" + notificationId + "/read"), stranger);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        JsonNode foreignBody = mapper.readTree(foreign.getResponse().getContentAsString());
        assertThat(foreignBody.get("code").asInt()).isEqualTo(40400);
        assertThat(foreignBody.get("data").isNull()).isTrue();

        MvcResult unknown = perform(patch("/api/notifications/1/read"), stranger);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);

        assertThat(firstItem(owner).get("read").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("帖子被删除后通知仍在列表：标题保持事件发生时的快照")
    void notificationSurvivesDeletedPost() throws Exception {
        Account author = account(UserStatus.ACTIVE);
        Account actor = account(UserStatus.ACTIVE);
        String postId = createPost(author, "会被删除");
        comment(postId, actor, "评论一下");
        assertThat(perform(delete("/api/posts/" + postId), author).getResponse().getStatus())
                .isEqualTo(200);

        JsonNode data = mapper.readTree(body(get("/api/notifications"), author)).get("data");

        assertThat(data.get("total").asLong()).isEqualTo(1);
        JsonNode item = data.get("items").get(0);
        assertThat(item.get("type").asText()).isEqualTo("post_comment");
        assertThat(item.get("postTitle").asText()).isEqualTo("会被删除");
    }

    @Test
    @DisplayName("未登录调用全部已读：401 与 40100")
    void readAllRequiresLogin() throws Exception {
        MvcResult result = perform(post("/api/notifications/read-all"), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(mapper.readTree(result.getResponse().getContentAsString()).get("code").asInt())
                .isEqualTo(40100);
    }

    private int unreadCount(Account account) throws Exception {
        return mapper.readTree(body(get("/api/notifications/unread-count"), account))
                .at("/data/unreadCount")
                .asInt();
    }

    private String firstItemId(Account account) throws Exception {
        return firstItem(account).get("id").asText();
    }

    private JsonNode firstItem(Account account) throws Exception {
        return mapper.readTree(body(get("/api/notifications"), account)).at("/data/items/0");
    }

    /** 无昵称时的回退口径：取标识后六位。 */
    private static String fallbackName(String userId) {
        String tail = userId.length() <= 6 ? userId : userId.substring(userId.length() - 6);
        return "用户" + tail;
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static Set<String> fields(JsonNode body) {
        Set<String> names = new HashSet<>();
        body.at("/data/fields").forEach(violation -> names.add(violation.get("field").asText()));
        return names;
    }

    private record Account(String token, String userId) {}

    private Account account(UserStatus status) {
        int id = USER_IDS.incrementAndGet();
        AuthUser user =
                AuthUserFixtures.user(
                        String.valueOf(id),
                        "notifications-" + id + "@example.com",
                        passwords.hash(PASSWORD),
                        status,
                        USER_CREATED_AT);
        users.save(user);
        return new Account(tokens.issue(user.id()), user.id());
    }

    private String createPost(Account author, String title) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("content", "正文");
        payload.put("tags", List.of());
        payload.put("status", "published");

        MvcResult result =
                perform(
                        post("/api/posts")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(payload)),
                        author);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return mapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asText();
    }

    private void vote(String postId, String type, Account account) throws Exception {
        MvcResult result =
                perform(
                        post("/api/posts/" + postId + "/vote")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"" + type + "\"}"),
                        account);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    private void collect(String postId, Account account) throws Exception {
        assertThat(
                        perform(post("/api/posts/" + postId + "/collect"), account)
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);
    }

    private void comment(String postId, Account account, String content) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("content", content);
        MvcResult result =
                perform(
                        post("/api/posts/" + postId + "/comments")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(payload)),
                        account);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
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
