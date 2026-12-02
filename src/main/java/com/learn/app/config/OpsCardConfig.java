package com.learn.app.config;

/**
 * 运营卡片静态配置项：`status` / `sortOrder` 仅用于过滤与排序，不对外下发。
 *
 * @param id 卡片唯一标识
 * @param title 卡片标题
 * @param imageUrl 卡片图片地址（前端静态路径或合法 http(s) URL）
 * @param linkUrl 卡片跳转地址
 * @param status 上架状态：`active` 上架，`hidden` 下架
 * @param sortOrder 排序值，升序
 */
public record OpsCardConfig(
        String id, String title, String imageUrl, String linkUrl, String status, int sortOrder) {}
