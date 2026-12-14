package com.learn.app.dto;

/** 全部标读的结果：{@code updatedCount} 只计本次从未读转为已读的条数，重复调用为 0。 */
public record ReadAllResponse(int updatedCount) {}
