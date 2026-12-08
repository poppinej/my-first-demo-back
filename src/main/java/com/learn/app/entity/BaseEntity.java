package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * 实体公共列：主键与四个审计字段，对应 database-convention 的五列。
 *
 * <p>主键由应用生成（雪花），因此没有 {@code @GeneratedValue}；时间列交给数据库写入，实体侧标 {@code insertable = false, updatable
 * = false} 并用 {@code @Generated} 回读，避免应用值覆盖数据库默认值。
 *
 * <p>本类不负责生成标识与时间：{@code id}、{@code createdAt}、{@code updatedAt}、 {@code deletedAt} 一律由 repository
 * 实现写入，service 不碰。
 */
@MappedSuperclass
public abstract class BaseEntity {

    @Id private Long id;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    @Generated(event = EventType.INSERT)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Version
    @Column(name = "version", nullable = false)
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
