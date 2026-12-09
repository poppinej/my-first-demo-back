package com.learn.app.repository;

import com.learn.app.controller.AttractionSummaryDTO;
import com.learn.app.entity.AttractionEntity;
import com.learn.app.entity.AttractionStatus;
import com.learn.app.entity.AttractionTopic;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 景点的 MySQL 实现：首页景点端点唯一的读取路径。
 *
 * <p>可见性（published + 未软删除）过滤写在查询里而不是基类的全局过滤：归档、审计与运营查询仍需看到草稿与已删除行。
 *
 * <p>{@code featured_rank} 首期不参与排序（design D6），首页仍是评分降序 + id 升序。
 */
@Repository
public class JpaAttractionStore implements AttractionStore {

    private final AttractionJpaRepository attractions;

    public JpaAttractionStore(AttractionJpaRepository attractions) {
        this.attractions = attractions;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AttractionSummaryDTO> list(int limit, String citySlug, String topic) {
        String city = normalize(citySlug);
        String topicCode = normalize(topic);
        AttractionTopic topicFilter = null;
        if (topicCode != null) {
            topicFilter = AttractionTopic.fromCode(topicCode);
            if (topicFilter == null) {
                return List.of();
            }
        }

        List<AttractionEntity> rows =
                attractions.findVisible(
                        AttractionStatus.PUBLISHED, city, topicFilter, Limit.of(limit));
        return rows.stream()
                .map(
                        row ->
                                new AttractionSummaryDTO(
                                        row.getSlug(),
                                        row.getName(),
                                        row.getCoverImageUrl(),
                                        row.getRating().doubleValue(),
                                        row.getBookingUrl()))
                .toList();
    }

    /** 筛选值归一化：去空白、转小写；空串视为不过滤（沿用旧静态目录的语义）。 */
    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }
}
