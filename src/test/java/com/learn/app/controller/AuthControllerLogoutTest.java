package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthCookieHeaders;
import com.learn.app.support.AuthUserFixtures;
import jakarta.servlet.http.Cookie;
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

/** 验收 auth-api：登出任意凭证状态返回 200，清除两枚 cookie 并撤销 refresh 族。 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerLogoutTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger IDS = new AtomicInteger(8000);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;

    private AuthUser seed(String email) {
        AuthUser user =
                AuthUserFixtures.active(
                        String.valueOf(IDS.incrementAndGet()),
                        email,
                        passwords.hash(PASSWORD),
                        Instant.now());
        users.save(user);
        return user;
    }

    private MvcResult login(String email) throws Exception {
        return mockMvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\""
                                                + email
                                                + "\",\"password\":\""
                                                + PASSWORD
                                                + "\"}"))
                .andReturn();
    }

    private MvcResult logout(String rawRefresh) throws Exception {
        return mockMvc.perform(
                        rawRefresh == null
                                ? post("/api/auth/logout")
                                : post("/api/auth/logout")
                                        .cookie(new Cookie("refresh_token", rawRefresh)))
                .andReturn();
    }

    private static List<String> cookies(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie");
    }

    private static String refreshValue(MvcResult result) {
        return AuthCookieHeaders.value(AuthCookieHeaders.header(cookies(result), "refresh_token"));
    }

    private static void assertClearsBothCookies(MvcResult result) {
        List<String> headers = cookies(result);
        assertThat(headers).hasSize(2);
        assertThat(AuthCookieHeaders.isClearing(AuthCookieHeaders.header(headers, "auth_token")))
                .isTrue();
        assertThat(AuthCookieHeaders.isClearing(AuthCookieHeaders.header(headers, "refresh_token")))
                .isTrue();
    }

    @Test
    @DisplayName("携带 refresh 登出：200 / code=0 / data=null，两枚清除型 cookie，refresh 随即失效")
    void logoutWithRefreshRevokesFamily() throws Exception {
        seed("logout@example.com");
        String raw = refreshValue(login("logout@example.com"));

        MvcResult result = logout(raw);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString())
                .contains("\"code\":0")
                .contains("\"data\":null");
        assertClearsBothCookies(result);

        MvcResult afterLogout =
                mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", raw)))
                        .andReturn();
        assertThat(afterLogout.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("无凭证登出：同样 200 并下发两枚清除型 cookie")
    void logoutWithoutCookiesStillSucceeds() throws Exception {
        MvcResult result = logout(null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":0");
        assertClearsBothCookies(result);
    }

    @Test
    @DisplayName("锁定账号登出：200，不返回 423")
    void lockedAccountLogoutReturnsOk() throws Exception {
        AuthUser user = seed("locked-logout@example.com");
        String raw = refreshValue(login("locked-logout@example.com"));
        users.save(user.withStatus(UserStatus.LOCKED, Instant.now()));

        MvcResult result =
                mockMvc.perform(post("/api/auth/logout").cookie(new Cookie("refresh_token", raw)))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":0");
        assertClearsBothCookies(result);
    }

    @Test
    @DisplayName("GET / PUT / DELETE 不生效：405 / 40500 且无 Set-Cookie")
    void nonPostMethodsRejected() throws Exception {
        for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.PUT, HttpMethod.DELETE)) {
            MvcResult result = mockMvc.perform(request(method, "/api/auth/logout")).andReturn();

            assertThat(result.getResponse().getStatus()).as("%s", method).isEqualTo(405);
            assertThat(result.getResponse().getContentAsString())
                    .as("%s", method)
                    .contains("\"code\":40500");
            assertThat(cookies(result)).as("%s", method).isEmpty();
        }
    }
}
