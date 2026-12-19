package com.learn.app.repository;

import com.learn.app.entity.AttractionEntity;
import com.learn.app.entity.AttractionStatus;
import com.learn.app.entity.AttractionTopic;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Pageable;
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

    /** 分页列表：与 {@link #findVisible} 同一套可见性/过滤/排序，join 城市一次性取展示字段（避免 N+1）。 */
    @Query(
            """
            SELECT a, c FROM AttractionEntity a, CityEntity c
            WHERE c.id = a.cityId
              AND c.deletedAt IS NULL
              AND a.status = :status
              AND a.deletedAt IS NULL
              AND (:city IS NULL OR c.slug = :city)
              AND (:topic IS NULL OR a.topic = :topic)
            ORDER BY a.rating DESC, a.id ASC
            """)
    List<Object[]> findPage(
            @Param("status") AttractionStatus status,
            @Param("city") String city,
            @Param("topic") AttractionTopic topic,
            Pageable pageable);

    /**
     * 详情单条：与列表同一套可见性，join 城市一次性取展示字段；不可见与不存在同形（空）。
     *
     * <p>返回 {@code List} 而非 {@code Optional<Object[]>}：Spring Data 会把后者的结果集包装成「行数组的数组」，语义不直观。
     */
    @Query(
            """
            SELECT a, c FROM AttractionEntity a, CityEntity c
            WHERE c.id = a.cityId
              AND c.deletedAt IS NULL
              AND a.status = :status
              AND a.deletedAt IS NULL
              AND a.slug = :slug
            """)
    List<Object[]> findVisibleBySlug(
            @Param("status") AttractionStatus status, @Param("slug") String slug);

    /** 分页总数：与 {@link #findPage} 同一套过滤条件，未 join 展示列。 */
    @Query(
            """
            SELECT COUNT(a) FROM AttractionEntity a, CityEntity c
            WHERE c.id = a.cityId
              AND c.deletedAt IS NULL
              AND a.status = :status
              AND a.deletedAt IS NULL
              AND (:city IS NULL OR c.slug = :city)
              AND (:topic IS NULL OR a.topic = :topic)
            """)
    long countVisible(
            @Param("status") AttractionStatus status,
            @Param("city") String city,
            @Param("topic") AttractionTopic topic);

    /** 知识索引分页：与列表同一套可见性（含城市未软删），评分降序 + id 升序；join 城市取城市名用于模板化。 */
    @Query(
            """
            SELECT a, c FROM AttractionEntity a, CityEntity c
            WHERE c.id = a.cityId
              AND c.deletedAt IS NULL
              AND a.status = :status
              AND a.deletedAt IS NULL
            ORDER BY a.rating DESC, a.id ASC
            """)
    List<Object[]> findVisibleForKnowledge(
            @Param("status") AttractionStatus status, Pageable pageable);

    /** 知识检索回表：按 id 批量取当前可见景点（含城市名），不可见行不返回。 */
    @Query(
            """
            SELECT a, c FROM AttractionEntity a, CityEntity c
            WHERE c.id = a.cityId
              AND c.deletedAt IS NULL
              AND a.status = :status
              AND a.deletedAt IS NULL
              AND a.id IN :ids
            ORDER BY a.rating DESC, a.id ASC
            """)
    List<Object[]> findVisibleByIds(
            @Param("status") AttractionStatus status, @Param("ids") Collection<Long> ids);
}
