package com.learn.app.controller;

import com.learn.app.common.ApiResponse;
import com.learn.app.config.HotPostCatalog;
import com.learn.app.config.OpsCardCatalog;
import com.learn.app.service.AttractionRankingService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 首页数据接口：运营卡片、热门帖子与热门景点。
 *
 * <p>景点经 {@link AttractionRankingService} 取数（默认榜单走缓存、筛选请求直读数据库），运营卡片与热门帖子仍读静态目录。
 *
 * <p>参数级约束由方法级校验处理，失败时统一映射为 400 + 40000。
 */
@Validated
@RestController
@RequestMapping("/api/home")
public class HomeController {

    /** kebab-case 标识：城市与主题共用同一约束。 */
    private static final String KEBAB_CASE = "^[a-z0-9]+(-[a-z0-9]+)*$";

    private final OpsCardCatalog opsCardCatalog;
    private final HotPostCatalog hotPostCatalog;
    private final AttractionRankingService attractionRankingService;

    public HomeController(
            OpsCardCatalog opsCardCatalog,
            HotPostCatalog hotPostCatalog,
            AttractionRankingService attractionRankingService) {
        this.opsCardCatalog = opsCardCatalog;
        this.hotPostCatalog = hotPostCatalog;
        this.attractionRankingService = attractionRankingService;
    }

    @GetMapping("/ops-cards")
    public ApiResponse<List<OpsCardDTO>> opsCards() {
        return ApiResponse.ok(opsCardCatalog.list());
    }

    /** 热门帖子：默认近 7 日、TOP5，可按城市/主题过滤。 */
    @GetMapping("/hot-posts")
    public ApiResponse<List<PostSummaryDTO>> hotPosts(
            @RequestParam(defaultValue = "7")
                    @Min(value = 1, message = "必须在 1 到 30 之间")
                    @Max(value = 30, message = "必须在 1 到 30 之间")
                    int days,
            @RequestParam(defaultValue = "5")
                    @Min(value = 1, message = "必须在 1 到 50 之间")
                    @Max(value = 50, message = "必须在 1 到 50 之间")
                    int limit,
            @RequestParam(required = false)
                    @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String city,
            @RequestParam(required = false)
                    @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String topic) {
        return ApiResponse.ok(hotPostCatalog.list(days, limit, city, topic));
    }

    /** 热门景点：按评分（热度）降序取 TOP8，可按城市/主题过滤。 */
    @GetMapping("/attractions")
    public ApiResponse<List<AttractionSummaryDTO>> attractions(
            @RequestParam(defaultValue = "8")
                    @Min(value = 1, message = "必须在 1 到 50 之间")
                    @Max(value = 50, message = "必须在 1 到 50 之间")
                    int limit,
            @RequestParam(required = false)
                    @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String city,
            @RequestParam(required = false)
                    @Pattern(regexp = KEBAB_CASE, message = "必须是 kebab-case 标识")
                    String topic) {
        return ApiResponse.ok(attractionRankingService.list(limit, city, topic));
    }
}
