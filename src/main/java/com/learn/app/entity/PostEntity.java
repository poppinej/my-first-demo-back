package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 帖子实体。
 *
 * <p>用可变 {@code class} 而非 {@code record}：JPA 实体需要无参构造、可变字段与代理能力（见 design D2）。
 *
 * <p>{@code tags} 进出都做不可变拷贝，避免 DTO 与实体共享可变引用（见 design D11）；持久化形态是 MySQL 的 {@code JSON} 数组列。
 *
 * <p>时间字段的写权限：{@code createdAt} / {@code updatedAt} 由数据库写，{@code publishedAt} 是业务时间，由 service 用注入的
 * {@code Clock} 计算后写入。
 */
@Entity
@Table(name = "posts")
public class PostEntity extends BaseEntity {

    @Column(name = "author_id", nullable = false)
    private long authorId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "cover_image", length = 2048)
    private String coverImage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "json")
    private List<String> tags = List.of();

    @Convert(converter = PostStatusConverter.class)
    @Column(nullable = false, length = 16)
    private PostStatus status = PostStatus.DRAFT;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** JPA 需要的无参构造；service 侧也用它组装新帖子。 */
    public PostEntity() {}

    public long getAuthorId() {
        return authorId;
    }

    public void setAuthorId(long authorId) {
        this.authorId = authorId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getCoverImage() {
        return coverImage;
    }

    public void setCoverImage(String coverImage) {
        this.coverImage = coverImage;
    }

    public List<String> getTags() {
        return List.copyOf(tags);
    }

    public void setTags(List<String> tags) {
        this.tags = List.copyOf(tags == null ? List.of() : tags);
    }

    public PostStatus getStatus() {
        return status;
    }

    public void setStatus(PostStatus status) {
        this.status = status;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }
}
