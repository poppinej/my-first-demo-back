package com.learn.app.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.controller.PostSummaryDTO;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * 热门帖子目录：启动时一次性读取静态数据集，请求期完成时间窗口、城市/主题过滤、热度排序与数量裁剪。
 *
 * <p>数据集缺失视为「暂无热门帖子」返回空列表；解析失败或来源不合法直接抛异常让应用启动失败（fail fast），避免把数据错误伪装成空列表。
 */
@Component
public class HotPostCatalog {

    static final int DEFAULT_DAYS = 7;
    static final int DEFAULT_LIMIT = 5;

    private static final Set<String> SUPPORTED_SOURCES = Set.of("reddit", "youtube");

    private final List<HotPostConfig> posts;
    private final Clock clock;

    public HotPostCatalog(
            @Value("${app.hot-posts.location:classpath:hot-posts.json}") Resource resource,
            ObjectMapper objectMapper,
            Clock clock) {
        this.clock = clock;
        this.posts = load(resource, objectMapper);
    }

    /** 返回时间窗口内、满足筛选条件、按热度降序裁剪后的帖子摘要。 */
    public List<PostSummaryDTO> list(int days, int limit, String city, String topic) {
        Instant windowStart = clock.instant().minus(days, ChronoUnit.DAYS);
        String cityFilter = normalize(city);
        String topicFilter = normalize(topic);

        return posts.stream()
                .filter(post -> !post.publishedAt().isBefore(windowStart))
                .filter(post -> matches(cityFilter, post.city()))
                .filter(post -> matches(topicFilter, post.topic()))
                .sorted(
                        Comparator.comparingInt(HotPostConfig::heatScore)
                                .reversed()
                                .thenComparing(
                                        HotPostConfig::publishedAt, Comparator.reverseOrder())
                                .thenComparing(HotPostConfig::id))
                .limit(limit)
                .map(
                        post ->
                                new PostSummaryDTO(
                                        post.id(),
                                        post.title(),
                                        post.source(),
                                        post.heatScore(),
                                        post.url()))
                .toList();
    }

    private static boolean matches(String filter, String value) {
        return filter == null || filter.equals(normalize(value));
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }

    private static List<HotPostConfig> load(Resource resource, ObjectMapper objectMapper) {
        if (!resource.exists()) {
            return List.of();
        }

        List<HotPostConfig> loaded;
        try (InputStream input = resource.getInputStream()) {
            loaded = objectMapper.readValue(input, new TypeReference<List<HotPostConfig>>() {});
        } catch (IOException ex) {
            throw new IllegalStateException("读取热门帖子数据集失败：" + resource, ex);
        }

        for (HotPostConfig post : loaded) {
            if (!SUPPORTED_SOURCES.contains(post.source())) {
                throw new IllegalStateException(
                        "热门帖子 source 不合法：" + post.id() + "=" + post.source());
            }
        }

        return List.copyOf(loaded);
    }
}
