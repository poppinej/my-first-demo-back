package com.learn.app.entity;

import java.time.Instant;
import java.util.List;

/**
 * 帖子实体。
 *
 * <p>用可变 {@code class} 而非 {@code record}：JPA 实体需要无参构造、可变字段与代理能力（见 design D2）。
 *
 * <p>{@code tags} 进出都做不可变拷贝，避免 DTO 与实体共享可变引用（见 design D11）。
 *
 * <p>时间字段的写权限：{@code createdAt} / {@code updatedAt} 由 repository 实现写，{@code publishedAt} 是业务时间，由
 * service 用注入的 {@code Clock} 计算后写入。
 */
public class PostEntity extends BaseEntity {

    private long authorId;
    private String title;
    private String content;
    private String coverImage;
    private List<String> tags = List.of();
    private PostStatus status = PostStatus.DRAFT;
    private Instant publishedAt;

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
