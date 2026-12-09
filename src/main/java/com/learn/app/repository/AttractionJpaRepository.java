package com.learn.app.repository;

import com.learn.app.entity.AttractionEntity;
import com.learn.app.entity.AttractionStatus;
import com.learn.app.entity.AttractionTopic;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 景点表的 Spring Data 入口，只由 {@link JpaAttractionStore} 使用。
 *
 * <p>城市过滤走 slug 子查询而不是显式 join：筛选项为空时同一条 JPQL 复用，避免按参数组合拼多条语句。
 */
public interface AttractionJpaRepository extends JpaRepository<AttractionEntity, Long> {

    /** 首页可见列表：published 且未软删除，可按城市 slug / 主题过滤，评分降序 + id 升序。 */
    @Query(
            """
            SELECT a FROM AttractionEntity a
            WHERE a.status = :status
              AND a.deletedAt IS NULL
              AND (:city IS NULL OR a.cityId IN
                   (SELECT c.id FROM CityEntity c
                    WHERE c.slug = :city AND c.deletedAt IS NULL))
              AND (:topic IS NULL OR a.topic = :topic)
            ORDER BY a.rating DESC, a.id ASC
            """)
    List<AttractionEntity> findVisible(
            @Param("status") AttractionStatus status,
            @Param("city") String city,
            @Param("topic") AttractionTopic topic,
            Limit limit);
}
