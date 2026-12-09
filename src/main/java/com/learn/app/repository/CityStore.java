package com.learn.app.repository;

import com.learn.app.dto.CityOptionDTO;
import java.util.List;

/** 城市读取接口：只服务筛选选项场景，返回启用中的城市。 */
public interface CityStore {

    /** 启用且未软删除的城市选项，按库内主键升序（种子顺序即产品城市顺序）。 */
    List<CityOptionDTO> listOptions();
}
