package com.learn.app.repository;

import com.learn.app.controller.AttractionSummaryDTO;
import com.learn.app.dto.AttractionDetailDTO;
import java.util.List;
import java.util.Optional;

/**
 * 景点读取接口：签名按「可翻译成一条 SQL」设计（沿用 PostStore 惯例），筛选、排序与裁剪都在实现里完成， 不在 controller 里对全表做 stream
 * 过滤——这样数据源变化时只换实现，调用方不动。
 */
public interface AttractionStore {

    /**
     * 首页热门景点：只含已发布且未软删除的景点，可按城市 slug / 主题过滤，评分降序 + id 升序，按 limit 裁剪。
     *
     * <p>筛选值为 {@code null} 或空白表示不过滤；未知主题按无匹配返回空列表（与旧静态目录的过滤语义一致）。
     */
    List<AttractionSummaryDTO> list(int limit, String citySlug, String topic);

    /**
     * 景点分页列表：可见性与过滤语义同 {@link #list}，`page` 从 1 开始；`total` 只计满足过滤条件的已发布景点数。
     *
     * <p>超出末页返回空 `items` 与真实 `total`；未知主题按无匹配返回空页。
     */
    AttractionPage listPage(int page, int size, String citySlug, String topic);

    /**
     * 景点详情：按 slug 取单条已发布且未软删除的景点（其所属城市也未软删除）。
     *
     * <p>不可见（未发布、景点软删、城市软删）或 slug 不存在时返回 {@link Optional#empty()}，两种情形同形。
     */
    Optional<AttractionDetailDTO> findDetail(String slug);
}
