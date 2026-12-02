package com.learn.app.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.controller.AttractionSummaryDTO;
import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * 热门景点目录：启动时一次性读取静态数据集，请求期完成城市/主题过滤、评分排序与数量裁剪。
 *
 * <p>数据集缺失视为「暂无热门景点」返回空列表；解析失败直接抛异常让应用启动失败（fail fast），避免把数据错误伪装成空列表。
 */
@Component
public class AttractionCatalog {

    static final int DEFAULT_LIMIT = 8;

    private final List<AttractionConfig> attractions;

    public AttractionCatalog(
            @Value("${app.attractions.location:classpath:attractions.json}") Resource resource,
            ObjectMapper objectMapper) {
        this.attractions = load(resource, objectMapper);
    }

    /** 返回满足筛选条件、按评分降序裁剪后的景点摘要。 */
    public List<AttractionSummaryDTO> list(int limit, String city, String topic) {
        String cityFilter = normalize(city);
        String topicFilter = normalize(topic);

        return attractions.stream()
                .filter(attraction -> matches(cityFilter, attraction.city()))
                .filter(attraction -> matches(topicFilter, attraction.topic()))
                .sorted(
                        Comparator.comparingDouble(AttractionConfig::rating)
                                .reversed()
                                .thenComparing(AttractionConfig::id))
                .limit(limit)
                .map(
                        attraction ->
                                new AttractionSummaryDTO(
                                        attraction.id(),
                                        attraction.name(),
                                        attraction.imageUrl(),
                                        attraction.rating(),
                                        attraction.url()))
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

    private static List<AttractionConfig> load(Resource resource, ObjectMapper objectMapper) {
        if (!resource.exists()) {
            return List.of();
        }

        List<AttractionConfig> loaded;
        try (InputStream input = resource.getInputStream()) {
            loaded = objectMapper.readValue(input, new TypeReference<List<AttractionConfig>>() {});
        } catch (IOException ex) {
            throw new IllegalStateException("读取热门景点数据集失败：" + resource, ex);
        }

        return List.copyOf(loaded);
    }
}
