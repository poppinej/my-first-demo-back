package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * 城市实体：最小列，供景点引用与后续城市 API / 页面消费。
 *
 * <p>{@code status} 列存在但首期不参与任何查询（design D5）；{@code nameEn} 为英文内容预留列，首期可空。
 */
@Entity
@Table(name = "cities")
public class CityEntity extends BaseEntity {

    @Column(nullable = false, length = 64)
    private String slug;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(name = "name_en", length = 128)
    private String nameEn;

    @Convert(converter = CityStatusConverter.class)
    @Column(nullable = false, length = 16)
    private CityStatus status = CityStatus.ACTIVE;

    public CityEntity() {}

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public void setNameEn(String nameEn) {
        this.nameEn = nameEn;
    }

    public CityStatus getStatus() {
        return status;
    }

    public void setStatus(CityStatus status) {
        this.status = status;
    }
}
