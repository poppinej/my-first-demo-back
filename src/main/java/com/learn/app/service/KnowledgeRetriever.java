package com.learn.app.service;

import java.util.List;

/** 平台知识检索端口：从窗口消息（不含 system）得到可注入系统提示词的资料条目；不可用时返回空列表。 */
public interface KnowledgeRetriever {

    List<KnowledgeItem> retrieve(List<AssistantPromptMessage> windowMessages);
}
