package com.learn.app.dto;

/** 城市选项：筛选下拉只展示对外字段，内部主键与状态不下发。 */
public record CityOptionDTO(String slug, String name) {}
