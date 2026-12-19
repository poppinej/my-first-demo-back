package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.repository.KnowledgeAttraction;
import com.learn.app.repository.KnowledgePost;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收知识文本模板与空白归一化：字段顺序固定、空字段省略、连续空白折叠为单空格。 */
class KnowledgeTextTest {

    @Test
    @DisplayName("景点：按固定模板拼接，字段内连续空白折叠为单空格并去首尾")
    void formatsAttractionTemplate() {
        KnowledgeAttraction attraction =
                new KnowledgeAttraction(
                        101L,
                        "  故宫博物院  ",
                        "北 京",
                        "history",
                        "世界现存\n规模最大\r\n的宫殿",
                        "北京市东城区景山前街4号",
                        "08:30-17:00（周一闭馆）",
                        "60 元（旺季）",
                        "## 亮点\n明清两代皇宫\n\n## 建议\n预留半天");

        String text = KnowledgeText.attractionText(attraction);

        assertThat(text)
                .isEqualTo(
                        "景点：故宫博物院｜城市：北 京｜主题：history｜简介：世界现存 规模最大 的宫殿"
                                + "｜地址：北京市东城区景山前街4号｜开放时间：08:30-17:00（周一闭馆）"
                                + "｜门票：60 元（旺季）｜介绍：## 亮点 明清两代皇宫 ## 建议 预留半天");
    }

    @Test
    @DisplayName("景点：空字段与纯空白字段省略，不留下空标签")
    void omitsBlankAttractionFields() {
        KnowledgeAttraction attraction =
                new KnowledgeAttraction(1L, "某景点", "  ", "nature", "只有简介", "   ", null, "", "\t\n");

        assertThat(KnowledgeText.attractionText(attraction)).isEqualTo("景点：某景点｜主题：nature｜简介：只有简介");
        assertThat(
                        KnowledgeText.attractionText(
                                new KnowledgeAttraction(
                                        2L, null, null, null, null, null, null, null, null)))
                .isEmpty();
    }

    @Test
    @DisplayName("帖子：标题、标签（逗号拼接）与正文按模板拼接并折叠空白")
    void formatsPostTemplate() {
        KnowledgePost post =
                new KnowledgePost(
                        7L, "北京三日游\n攻略", "第一天  去故宫\n\n第二天去长城", List.of("city-walk", "food"));

        assertThat(KnowledgeText.postText(post))
                .isEqualTo("标题：北京三日游 攻略｜标签：city-walk，food｜正文：第一天 去故宫 第二天去长城");
    }

    @Test
    @DisplayName("帖子：空标签与空白标题省略")
    void omitsEmptyPostFields() {
        assertThat(KnowledgeText.postText(new KnowledgePost(8L, "只有正文", "内容\n\n续行", List.of())))
                .isEqualTo("标题：只有正文｜正文：内容 续行");
        assertThat(KnowledgeText.postText(new KnowledgePost(9L, "  ", "正文", List.of("food"))))
                .isEqualTo("标签：food｜正文：正文");
        assertThat(KnowledgeText.postText(new KnowledgePost(10L, null, null, List.of()))).isEmpty();
    }
}
