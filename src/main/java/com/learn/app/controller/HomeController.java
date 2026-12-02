package com.learn.app.controller;

import com.learn.app.common.ApiResponse;
import com.learn.app.config.OpsCardCatalog;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 首页数据接口：目前仅提供运营卡片，过滤/排序/裁剪由 {@link OpsCardCatalog} 完成。 */
@RestController
@RequestMapping("/api/home")
public class HomeController {

    private final OpsCardCatalog opsCardCatalog;

    public HomeController(OpsCardCatalog opsCardCatalog) {
        this.opsCardCatalog = opsCardCatalog;
    }

    @GetMapping("/ops-cards")
    public ApiResponse<List<OpsCardDTO>> opsCards() {
        return ApiResponse.ok(opsCardCatalog.list());
    }
}
