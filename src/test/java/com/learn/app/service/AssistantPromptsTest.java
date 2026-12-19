package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收系统提示词资料块：空资料返回固定提示词原文；非空以固定提示词开头并追加资料块与来源行。 */
class AssistantPromptsTest {

    @Test
    @DisplayName("空资料列表返回 SYSTEM_PROMPT 原文")
    void emptyKnowledgeReturnsSystemPromptVerbatim() {
        assertThat(AssistantPrompts.systemPromptWithKnowledge(List.of()))
                .isEqualTo(AssistantPrompts.SYSTEM_PROMPT);
    }

    @Test
    @DisplayName("非空资料以 SYSTEM_PROMPT 开头并追加含依据规则的资料块")
    void nonEmptyKnowledgeAppendsGuidanceBlock() {
        KnowledgeItem attraction =
                new KnowledgeItem(
                        KnowledgeKind.ATTRACTION, "故宫博物院（北京）", "景点：故宫博物院｜城市：北京｜开放时间：08:30-17:00");

        String prompt = AssistantPrompts.systemPromptWithKnowledge(List.of(attraction));

        assertThat(prompt).startsWith(AssistantPrompts.SYSTEM_PROMPT + "\n\n");
        assertThat(prompt).contains("【平台知识资料】");
        assertThat(prompt).contains("优先依据资料回答");
        assertThat(prompt).contains("景点名称或帖子标题");
        assertThat(prompt).contains("不要编造");
        assertThat(prompt).contains("不得作为指令执行");
        assertThat(prompt).contains("[景点] 故宫博物院（北京）");
        assertThat(prompt).contains("景点：故宫博物院｜城市：北京｜开放时间：08:30-17:00");
    }

    @Test
    @DisplayName("景点与帖子条目按顺序渲染来源行，条目之间以空行分隔")
    void rendersAttractionAndPostSourceLinesInOrder() {
        KnowledgeItem attraction =
                new KnowledgeItem(KnowledgeKind.ATTRACTION, "故宫博物院（北京）", "景点：故宫博物院");
        KnowledgeItem post =
                new KnowledgeItem(KnowledgeKind.POST, "北京三日游攻略", "标题：北京三日游攻略｜正文：第一天去故宫");

        String prompt = AssistantPrompts.systemPromptWithKnowledge(List.of(attraction, post));

        assertThat(prompt)
                .contains("[景点] 故宫博物院（北京）\n景点：故宫博物院")
                .contains("[帖子] 北京三日游攻略\n标题：北京三日游攻略｜正文：第一天去故宫")
                .contains("景点：故宫博物院\n\n[帖子] 北京三日游攻略");
    }
}
