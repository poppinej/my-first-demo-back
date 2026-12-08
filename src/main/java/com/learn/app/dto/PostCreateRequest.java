package com.learn.app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 创建帖子的请求体。
 *
 * <p>组件声明顺序 {@code title -> content -> coverImage -> tags -> status} 同时决定 {@code data.fields}
 * 的排列顺序（全局异常出口按 record 组件顺序排序），调整顺序会改变前端标红顺序。
 *
 * <p>{@code status} 用 {@code String} 而不是枚举：非法取值必须以字段级错误返回 400；若声明为枚举， Jackson 会在绑定阶段抛 {@code
 * HttpMessageNotReadableException}，拿不到 {@code data.fields}。 取值到 {@code PostStatus} 的转换在 service
 * 层完成。
 *
 * <p>标签的去重保序与正文原样存储都不在 DTO 层：DTO 只判长度与格式。
 */
public record PostCreateRequest(
        @NotBlank(message = "标题不能为空") @Size(max = 200, message = "标题不超过 200 字符") String title,
        @NotBlank(message = "正文不能为空") @Size(max = 50000, message = "正文不超过 50000 字符") String content,
        @Size(max = 2048, message = "封面地址不超过 2048 字符")
                @Pattern(regexp = "https?://\\S+", message = "封面地址必须是 http 或 https 绝对地址")
                String coverImage,
        @Size(max = 8, message = "标签最多 8 个")
                List<
                                @Size(min = 1, max = 32, message = "标签长度为 1-32 字符")
                                @Pattern(
                                        regexp = "[a-z0-9]+(-[a-z0-9]+)*",
                                        message = "标签必须是小写 kebab-case")
                                String>
                        tags,
        @Pattern(regexp = "draft|published", message = "状态只能是 draft 或 published") String status) {}
