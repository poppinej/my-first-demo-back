package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.LoginAttemptStore;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthUserFixtures;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 验收 auth-api：媒体类型只比到分号、非法 JSON 与错误方法都不得改变账号与失败计数。 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerConstraintTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger IDS = new AtomicInteger(5000);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private LoginAttemptStore attempts;
    @Autowired private PasswordService passwords;

    private AuthUser seed(String email) {
        users.save(
                AuthUserFixtures.active(
                        String.valueOf(IDS.incrementAndGet()),
                        email,
                        passwords.hash(PASSWORD),
                        Instant.now()));
        // created_at 由数据库写入，回读后的样本才是「未被改动」断言该比对的基准
        return users.findByEmail(email).orElseThrow();
    }

    private static void assertNoCookies(MvcResult result) {
        assertThat(result.getResponse().getHeaders("Set-Cookie")).isEmpty();
    }

    private static String json(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    @DisplayName("表单编码返回 415/41500，不建号、不计数、不下发 cookie")
    void formEncodedRejected() throws Exception {
        String email = "form@example.com";
        seed(email);

        MvcResult login =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                        .content("email=" + email + "&password=" + PASSWORD))
                        .andReturn();

        assertThat(login.getResponse().getStatus()).isEqualTo(415);
        assertThat(login.getResponse().getContentAsString()).contains("\"code\":41500");
        assertNoCookies(login);
        assertThat(attempts.snapshot(email).failures()).isZero();

        MvcResult register =
                mockMvc.perform(
                                post("/api/auth/register")
                                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                        .content("email=form-new@example.com&password=" + PASSWORD))
                        .andReturn();

        assertThat(register.getResponse().getStatus()).isEqualTo(415);
        assertThat(register.getResponse().getContentAsString()).contains("\"code\":41500");
        assertNoCookies(register);
        assertThat(users.findByEmail("form-new@example.com")).isEmpty();
    }

    @Test
    @DisplayName("媒体类型只比较分号前的值：charset 参数可用，text/plain 带 json 参数仍被拒")
    void mediaTypeComparesOnlyBeforeSemicolon() throws Exception {
        String email = "charset@example.com";
        seed(email);

        MvcResult accepted =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType("application/json;charset=UTF-8")
                                        .content(json(email, PASSWORD)))
                        .andReturn();

        assertThat(accepted.getResponse().getStatus()).isEqualTo(200);
        assertThat(accepted.getResponse().getContentAsString()).contains("\"code\":0");
        assertThat(accepted.getResponse().getHeaders("Set-Cookie")).hasSize(2);

        MvcResult rejected =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType("text/plain; profile=application/json")
                                        .content(json(email, PASSWORD)))
                        .andReturn();

        assertThat(rejected.getResponse().getStatus()).isEqualTo(415);
        assertThat(rejected.getResponse().getContentAsString()).contains("\"code\":41500");
        assertNoCookies(rejected);
    }

    @Test
    @DisplayName("非法 JSON 返回 400/40000，不记失败次数也不锁定")
    void malformedJsonRejected() throws Exception {
        String email = "broken@example.com";
        seed(email);

        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"email\":\""
                                                        + email
                                                        + "\",\"password\":\""
                                                        + PASSWORD))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40000");
        assertNoCookies(result);
        assertThat(attempts.snapshot(email).failures()).isZero();
        assertThat(attempts.snapshot(email).lockedUntil()).isNull();
    }

    @Test
    @DisplayName("凭证接口的 GET / PUT / DELETE 一律 405/40500 且不改动账号")
    void nonPostMethodsRejected() throws Exception {
        String email = "method@example.com";
        AuthUser user = seed(email);

        for (String path : List.of("/api/auth/login", "/api/auth/register")) {
            for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.PUT, HttpMethod.DELETE)) {
                MvcResult result = mockMvc.perform(request(method, path)).andReturn();

                assertThat(result.getResponse().getStatus())
                        .as("%s %s", method, path)
                        .isEqualTo(405);
                assertThat(result.getResponse().getContentAsString())
                        .as("%s %s", method, path)
                        .contains("\"code\":40500");
                assertNoCookies(result);
            }
        }

        assertThat(users.findById(user.id())).contains(user);
        assertThat(attempts.snapshot(email).failures()).isZero();
    }
}
