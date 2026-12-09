package com.learn.app.repository;

import com.learn.app.dto.CityOptionDTO;
import com.learn.app.entity.CityStatus;
import java.util.List;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 城市选项的 MySQL 实现：只返回启用且未软删除的城市。 */
@Repository
public class JpaCityStore implements CityStore {

    private final CityJpaRepository cities;

    public JpaCityStore(CityJpaRepository cities) {
        this.cities = cities;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CityOptionDTO> listOptions() {
        return cities.findByStatusAndDeletedAtIsNullOrderByIdAsc(CityStatus.ACTIVE).stream()
                .map(city -> new CityOptionDTO(city.getSlug(), city.getName()))
                .toList();
    }
}
