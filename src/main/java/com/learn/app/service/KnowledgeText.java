package com.learn.app.service;

import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import java.util.ArrayList;
import java.util.List;

/**
 * 知识文本模板与空白归一化：把公开资料拼成索引与资料注入共用的模板文本。
 *
 * <p>连续空白折叠为单空格、去首尾空白；模板中值为空或纯空白的字段整段省略。此处不做长度截断——超长文本由 {@link KnowledgeChunker} 按 token
 * 切块，注入侧再由检索器的字符预算截断。
 */
public final class KnowledgeText {

    private static final String FIELD_SEPARATOR = "｜";
    private static final String TAG_SEPARATOR = "，";

    private KnowledgeText() {}

    /** 景点模板：景点｜城市｜主题｜简介｜地址｜开放时间｜门票｜介绍（空字段省略）。 */
    public static String attractionText(KnowledgeAttraction attraction) {
        if (attraction == null) {
            return "";
        }
        return join(
                field("景点", attraction.name()),
                field("城市", attraction.cityName()),
                field("主题", attraction.topic()),
                field("简介", attraction.summary()),
                field("地址", attraction.address()),
                field("开放时间", attraction.openingHours()),
                field("门票", attraction.ticketPrice()),
                field("介绍", attraction.description()));
    }

    /** 帖子模板：标题｜标签（逗号拼接）｜正文（空字段省略）。 */
    public static String postText(KnowledgePost post) {
        if (post == null) {
            return "";
        }
        String tags =
                post.tags().stream()
                        .map(KnowledgeText::normalize)
                        .filter(value -> !value.isEmpty())
                        .reduce((left, right) -> left + TAG_SEPARATOR + right)
                        .orElse("");
        return join(field("标题", post.title()), field("标签", tags), field("正文", post.content()));
    }

    /** 连续空白折叠为单空格并去首尾；{@code null} 视为空串。 */
    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    private static String field(String label, String rawValue) {
        String value = normalize(rawValue);
        return value.isEmpty() ? "" : label + "：" + value;
    }

    private static String join(String... parts) {
        List<String> present = new ArrayList<>();
        for (String part : parts) {
            if (!part.isEmpty()) {
                present.add(part);
            }
        }
        return String.join(FIELD_SEPARATOR, present);
    }
}
