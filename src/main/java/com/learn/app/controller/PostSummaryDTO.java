package com.learn.app.controller;

/** 热门帖子摘要：只包含前端渲染需要的字段，发布时间与筛选字段不下发。 */
public record PostSummaryDTO(String id, String title, String source, int heatScore, String url) {}
