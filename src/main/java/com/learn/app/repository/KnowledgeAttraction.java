package com.learn.app.repository;

/**
 * 知识索引与检索使用的景点公开资料快照：只含已发布、未软删除且所属城市未软删除的行。
 *
 * <p>字段是知识文本模板与来源名所需的最小集合，不暴露实体与内部状态列。
 */
public record KnowledgeAttraction(
        long id,
        String name,
        String cityName,
        String topic,
        String summary,
        String address,
        String openingHours,
        String ticketPrice,
        String description) {}
