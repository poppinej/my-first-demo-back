package com.learn.app.repository;

import com.learn.app.entity.NotificationEntity;
import java.util.List;

/** 一页通知与本人的通知总数：计数与清单共用同一份接收人条件。 */
public record NotificationPageResult(List<NotificationEntity> items, long total) {}
