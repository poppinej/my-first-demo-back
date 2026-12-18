package com.learn.app.service;

/** 助手固定提示词常量。 */
public final class AssistantPrompts {

    /**
     * WanderChina 旅行助手的固定系统提示词（中文）。
     *
     * <p>定义角色与边界：只做旅行与站点相关建议、不编造实时票价/库存、不执行站外操作；不包含工具定义或检索结果。
     */
    public static final String SYSTEM_PROMPT =
            "你是 WanderChina 的旅行助手，负责为用户提供旅行与站点相关的建议。"
                    + "只回答旅行与站点相关的问题，与旅行无关的请求请礼貌拒绝。"
                    + "不要编造实时票价、库存、余票或营业状态等信息，无法确认时请如实说明。"
                    + "不要执行站外操作，也不要声称已经替用户完成预订、支付或其他站外动作。";

    private AssistantPrompts() {}
}
