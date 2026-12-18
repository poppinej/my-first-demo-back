package com.learn.app.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 验收 api-convention：统一响应结构与错误语义。 */
@SpringBootTest
@AutoConfigureMockMvc
class GlobalExceptionHandlerTest {

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("成功响应使用 {code,message,data} 结构")
    void successUsesUnifiedStructure() throws Exception {
        mockMvc.perform(get("/api/probe/ok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.data.value").value("hello"));
    }

    @Test
    @DisplayName("受控业务异常映射为对应 HTTP 状态与非 0 code")
    void businessExceptionMapsToStatusAndCode() throws Exception {
        mockMvc.perform(get("/api/probe/business"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("名称不合法"));
    }

    @Test
    @DisplayName("无权操作返回 403 与 40301，且 data 为空")
    void postForbiddenMapsToForbiddenStatus() throws Exception {
        mockMvc.perform(get("/api/probe/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301))
                .andExpect(jsonPath("$.message").value("无权操作该帖子"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("删除他人评论返回 403 与 40302，且 data 为空")
    void commentForbiddenMapsToForbiddenStatus() throws Exception {
        mockMvc.perform(get("/api/probe/comment-forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40302))
                .andExpect(jsonPath("$.message").value("无权删除该评论"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("未捕获异常返回 500 与通用错误码")
    void unexpectedExceptionReturnsInternalError() throws Exception {
        mockMvc.perform(get("/api/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(50000));
    }

    @Test
    @DisplayName("未知路径返回统一错误体而非默认错误页")
    void unknownPathReturnsUnifiedBody() throws Exception {
        mockMvc.perform(get("/api/not-exists"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(40400))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("不支持的方法返回 405 与 40500")
    void unsupportedMethodReturnsMethodNotAllowedCode() throws Exception {
        mockMvc.perform(get("/api/probe/validate"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(40500));
    }

    @Test
    @DisplayName("不支持的媒体类型返回 415 与 41500")
    void unsupportedMediaTypeReturnsUnsupportedMediaTypeCode() throws Exception {
        mockMvc.perform(
                        post("/api/probe/validate")
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("name=x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value(41500));
    }

    @Test
    @DisplayName("参数校验失败返回字段级错误")
    void validationFailureListsField() throws Exception {
        mockMvc.perform(
                        post("/api/probe/validate")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field").value("name"))
                .andExpect(jsonPath("$.data.fields[0].message").value("名称不能为空"))
                .andExpect(jsonPath("$.data.fields[0].*", hasSize(2)))
                .andExpect(jsonPath("$.data[0]").doesNotExist())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("字段级错误按 DTO 组件声明顺序排列")
    void fieldErrorsFollowDeclarationOrder() throws Exception {
        mockMvc.perform(
                        post("/api/probe/ordered")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields", hasSize(3)))
                .andExpect(jsonPath("$.data.fields[0].field").value("title"))
                .andExpect(jsonPath("$.data.fields[1].field").value("content"))
                .andExpect(jsonPath("$.data.fields[2].field").value("status"));
    }

    @Test
    @DisplayName("方法参数校验失败同样返回 data.fields")
    void constraintViolationAlsoListsFields() throws Exception {
        mockMvc.perform(get("/api/probe/bounded").param("size", "99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("size")))
                .andExpect(jsonPath("$.data.fields[0].*", hasSize(2)))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("容器级错误端点也返回统一响应体")
    void errorEndpointReturnsUnifiedBody() throws Exception {
        mockMvc.perform(get("/error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(50000))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("并发更新冲突返回 409 与 40900，message 可直接展示且不泄漏实体信息")
    void optimisticLockConflictReturnsConflictCode() throws Exception {
        mockMvc.perform(get("/api/probe/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40900))
                .andExpect(jsonPath("$.message").value("数据已被其他操作更新，请刷新后重试"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(content().string(not(containsString("PostEntity"))))
                .andExpect(content().string(not(containsString("OptimisticLocking"))));
    }

    @Test
    @DisplayName("AI 助手不可用返回 503 与 50300，且 data 为空")
    void assistantUnavailableMapsToServiceUnavailable() throws Exception {
        mockMvc.perform(get("/api/probe/assistant-unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(50300))
                .andExpect(jsonPath("$.message").value("AI 助手暂时不可用，请稍后再试"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("50300 段位与 HTTP 503 一致，且全部错误码前三位于状态一致")
    void assistantUnavailableCodeMatchesServiceUnavailableStatus() {
        assertThat(ErrorCode.ASSISTANT_UNAVAILABLE.code()).isEqualTo(50300);
        assertThat(ErrorCode.ASSISTANT_UNAVAILABLE.status())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        for (ErrorCode errorCode : ErrorCode.values()) {
            assertThat(errorCode.code() / 100)
                    .as(
                            "错误码 %s（%d）的段位应与 HTTP %d 一致",
                            errorCode, errorCode.code(), errorCode.status().value())
                    .isEqualTo(errorCode.status().value());
        }
    }

    @Test
    @DisplayName("500 响应不泄漏异常类名、堆栈与 SQL 片段")
    void unexpectedExceptionResponseHasNoInternals() throws Exception {
        mockMvc.perform(get("/api/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(not(containsString("IllegalStateException"))))
                .andExpect(content().string(not(containsString("select * from"))))
                .andExpect(content().string(not(containsString("com.learn.app"))));
    }
}
