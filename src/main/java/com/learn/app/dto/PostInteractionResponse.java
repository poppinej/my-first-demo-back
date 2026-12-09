package com.learn.app.dto;

/**
 * 互动快照：一篇帖子的赞、踩、收藏计数与调用方的个人状态。
 *
 * <p>独立成端点而不是内联进帖子详情：详情响应的键集合已被契约固定为 10 项，塞进去会改变既有形状（design D2）。
 *
 * <p>{@code userVote} 用措辞取值（{@code up} / {@code down}），无票或匿名时为 {@code null}；计数字段是数字不是字符串， 与本项目"64
 * 位标识字符串化"的规则无关。
 */
public record PostInteractionResponse(
        long upCount, long downCount, long collectCount, String userVote, boolean userCollected) {}
