package com.learn.app.controller;

/**
 * 运营卡片下发结构：仅四个业务字段，`status` 与 `sortOrder` 属内部字段，不下发。
 *
 * @param id 卡片唯一标识
 * @param title 卡片标题
 * @param imageUrl 卡片图片地址
 * @param linkUrl 卡片跳转地址
 */
public record OpsCardDTO(String id, String title, String imageUrl, String linkUrl) {}
