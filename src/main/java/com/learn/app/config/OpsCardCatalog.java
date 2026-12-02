package com.learn.app.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.controller.OpsCardDTO;
import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * 运营卡片目录：启动时一次性读取静态配置，完成上架过滤、排序与数量裁剪。
 *
 * <p>配置缺失视为「今日无运营位」返回空列表；配置解析失败直接抛异常让应用启动失败（fail fast），避免把配置错误伪装成空运营位。
 */
@Component
public class OpsCardCatalog {

    /** 首页运营位最多展示的卡片数。 */
    static final int MAX_CARDS = 3;

    private static final String ACTIVE_STATUS = "active";

    private final List<OpsCardDTO> cards;

    public OpsCardCatalog(
            @Value("${app.ops-cards.location:classpath:ops-cards.json}") Resource resource,
            ObjectMapper objectMapper) {
        this.cards = load(resource, objectMapper);
    }

    /** 返回可直接下发的运营卡片（已过滤、已排序、已裁剪）。 */
    public List<OpsCardDTO> list() {
        return cards;
    }

    private static List<OpsCardDTO> load(Resource resource, ObjectMapper objectMapper) {
        if (!resource.exists()) {
            return List.of();
        }

        List<OpsCardConfig> configs;
        try (InputStream input = resource.getInputStream()) {
            configs = objectMapper.readValue(input, new TypeReference<List<OpsCardConfig>>() {});
        } catch (IOException ex) {
            throw new IllegalStateException("读取运营卡片配置失败：" + resource, ex);
        }

        return configs.stream()
                .filter(config -> ACTIVE_STATUS.equalsIgnoreCase(config.status()))
                .sorted(Comparator.comparingInt(OpsCardConfig::sortOrder))
                .limit(MAX_CARDS)
                .map(
                        config ->
                                new OpsCardDTO(
                                        config.id(),
                                        config.title(),
                                        config.imageUrl(),
                                        config.linkUrl()))
                .toList();
    }
}
