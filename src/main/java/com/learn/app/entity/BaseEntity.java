package com.learn.app.entity;

import java.time.Instant;

/**
 * 实体公共列：主键与四个审计字段，对应 database-convention 的五列。
 *
 * <p>本单元不引入 JPA：迁移到 MySQL 时只给本类补 {@code @MappedSuperclass} / {@code @Id} /
 * {@code @Column(insertable = false, updatable = false)} / {@code @Version}，字段名与类型不变。
 *
 * <p>本类不负责生成标识与时间：{@code id}、{@code createdAt}、{@code updatedAt}、 {@code deletedAt} 一律由 repository
 * 实现写入，service 不碰。
 */
public abstract class BaseEntity {

    private Long id;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
    private int version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }
}
