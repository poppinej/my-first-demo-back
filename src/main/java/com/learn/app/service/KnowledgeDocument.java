package com.learn.app.service;

/**
 * 写入向量索引的最小知识文档：一个来源可能被 {@link KnowledgeChunker} 切为多个块，每块一个文档。
 *
 * @param id 带块序号的文档标识：{@code attraction:{id}#{chunkIndex}} 或 {@code post:{id}#{chunkIndex}}
 * @param sourceType 来源类型：{@code attraction} / {@code post}
 * @param sourceId 来源主键的十进制字符串
 * @param text 该块正文
 */
public record KnowledgeDocument(String id, String sourceType, String sourceId, String text) {}
