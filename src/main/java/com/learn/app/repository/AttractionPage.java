package com.learn.app.repository;

import com.learn.app.dto.AttractionListItemDTO;
import java.util.List;

/** 景点分页切片：`items` 为当前页条目，`total` 为满足过滤条件的总条数（与页大小无关）。 */
public record AttractionPage(List<AttractionListItemDTO> items, long total) {}
