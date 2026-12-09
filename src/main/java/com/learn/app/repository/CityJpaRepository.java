package com.learn.app.repository;

import com.learn.app.entity.CityEntity;
import com.learn.app.entity.CityStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** 城市表的 Spring Data 入口，只由 {@link JpaCityStore} 使用。 */
public interface CityJpaRepository extends JpaRepository<CityEntity, Long> {

    List<CityEntity> findByStatusAndDeletedAtIsNullOrderByIdAsc(CityStatus status);
}
