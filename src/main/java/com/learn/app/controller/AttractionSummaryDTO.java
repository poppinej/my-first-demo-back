package com.learn.app.controller;

/** 热门景点摘要：只包含前端渲染需要的字段，城市与主题等筛选字段不下发。 */
public record AttractionSummaryDTO(
        String id, String name, String imageUrl, double rating, String url) {}
