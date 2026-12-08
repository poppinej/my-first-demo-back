package com.learn.app.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 编辑帖子的请求体：所有字段都可省略，省略即保持原值。
 *
 * <p><b>为什么不是 record</b>（对「DTO 用 record」的豁免，理由见 tasks.md）：PATCH 必须区分「字段省略」与 「显式提交 {@code
 * null}」——{@code coverImage: null} 是清空，省略是保持原值。record 在 Jackson 里两者 都会落成 {@code
 * null}，无法表达这个差别。setter 只在 JSON 中出现该键时被调用，因此用它记录「出现过的字段」。
 *
 * <p>「可省略」与「提交了就必须合法」并存，因此文本字段用 {@code (?s).*\S.*} 而不是 {@code @NotBlank} ——后者会把合法的 {@code null}
 * 判成空白。{@code (?s)} 让正文里的换行也能匹配。
 */
public class PostUpdateRequest {

    private final Set<String> presentedFields = new HashSet<>();

    @Pattern(regexp = "(?s).*\\S.*", message = "标题不能为空")
    @Size(max = 200, message = "标题不超过 200 字符")
    private String title;

    @Pattern(regexp = "(?s).*\\S.*", message = "正文不能为空")
    @Size(max = 50000, message = "正文不超过 50000 字符")
    private String content;

    @Size(max = 2048, message = "封面地址不超过 2048 字符")
    @Pattern(regexp = "https?://\\S+", message = "封面地址必须是 http 或 https 绝对地址")
    private String coverImage;

    @Size(max = 8, message = "标签最多 8 个")
    private List<
                    @Size(min = 1, max = 32, message = "标签长度为 1-32 字符")
                    @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*", message = "标签必须是小写 kebab-case")
                    String>
            tags;

    @Pattern(regexp = "draft|published", message = "状态只能是 draft 或 published")
    private String status;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
        presentedFields.add("title");
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
        presentedFields.add("content");
    }

    public String getCoverImage() {
        return coverImage;
    }

    public void setCoverImage(String coverImage) {
        this.coverImage = coverImage;
        presentedFields.add("coverImage");
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
        presentedFields.add("tags");
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
        presentedFields.add("status");
    }

    /** 请求体里是否出现过该字段：用于区分「清空」与「保持原值」。 */
    public boolean isPresent(String field) {
        return presentedFields.contains(field);
    }

    /** 空补丁判定：所有可识别字段都未出现时为 {@code true}，service 应拒绝这种请求。 */
    public boolean hasNoRecognizedField() {
        return presentedFields.isEmpty();
    }
}
