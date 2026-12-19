package com.learn.app.service;

/** 注入系统提示词的一条平台知识资料：来源类别、来源名（景点名或帖子标题）与正文。 */
public record KnowledgeItem(KnowledgeKind kind, String sourceName, String body) {}
