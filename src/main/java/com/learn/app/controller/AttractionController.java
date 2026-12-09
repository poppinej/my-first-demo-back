package com.learn.app.controller;

import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.AttractionDetailDTO;
import com.learn.app.dto.AttractionPageResponse;
import com.learn.app.dto.CityOptionDTO;
import com.learn.app.repository.AttractionPage;
import com.learn.app.repository.AttractionStore;
import com.learn.app.repository.CityStore;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 景点浏览接口：分页列表、详情与城市选项。
 *
 * <p>参数级约束由方法级校验处理，失败时统一映射为 400 + 40000；格式合法但无匹配的过滤值按空页返回（与首页景点端点语义一致）。
 * 详情端点不可见（未发布/软删/城市软删）与不存在同形，返回 404 + 40400。
 */
@Validated
@RestController
public class AttractionController {

    /** kebab-case 标识：城市与主题共用同一约束。 */
    private static final String KEBAB_CASE = "^[a-z0-9]+(-[a-z0-9]+)*$";

    private final AttractionStore attractionStore;
    private final CityStore cityStore;

    public AttractionController(AttractionStore attractionStore, CityStore cityStore) {
        this.attractionStore = attractionStore;
        this.cityStore = cityStore;
    }

    /** 景点分页列表：评分降序 + id 升序，可按城市/主题过滤。 */
    @GetMapping("/api/attractions")
    public ApiResponse<AttractionPageResponse> attractions(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "必须大于等于 1") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "必须在 1 到 50 之间")
                    @Max(value = 50, message = "必须在 1 到 50 之间")
                    int size,
            @RequestParam(required = false)
                    @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String city,
            @RequestParam(required = false)
                    @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String topic) {
        AttractionPage slice = attractionStore.listPage(page, size, city, topic);
        boolean hasMore = (long) page * size < slice.total();
        return ApiResponse.ok(
                new AttractionPageResponse(slice.items(), page, size, slice.total(), hasMore));
    }

    /** 景点详情：按 slug 取单个已发布景点；不可见与不存在同形返回 404 + 40400。 */
    @GetMapping("/api/attractions/{slug}")
    public ApiResponse<AttractionDetailDTO> attractionDetail(
            @PathVariable @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String slug) {
        AttractionDetailDTO detail =
                attractionStore
                        .findDetail(slug)
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return ApiResponse.ok(detail);
    }

    /** 城市筛选选项：只含启用中的城市，按种子顺序排列。 */
    @GetMapping("/api/cities")
    public ApiResponse<List<CityOptionDTO>> cities() {
        return ApiResponse.ok(cityStore.listOptions());
    }
}
