package com.learn.app.entity;

import com.learn.app.auth.store.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * 账号实体：{@code users} 表。
 *
 * <p>放在 {@code entity/} 而不是 {@code auth/}：包结构按层划分，{@code auth.*} 是历史豁免区、不再加文件（ADR-0009）。
 *
 * <p>口令只存散列；{@code passwordChangedAt} 是业务时间，由 service 用注入的 {@code Clock} 计算。
 */
@Entity
@Table(name = "users")
public class UserEntity extends BaseEntity {

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 64)
    private String nickname;

    @Convert(converter = UserStatusConverter.class)
    @Column(nullable = false, length = 32)
    private UserStatus status;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    /** JPA 需要的无参构造；repository 侧也用它组装新账号。 */
    public UserEntity() {}

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public UserStatus getStatus() {
        return status;
    }

    public void setStatus(UserStatus status) {
        this.status = status;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public void setPasswordChangedAt(Instant passwordChangedAt) {
        this.passwordChangedAt = passwordChangedAt;
    }
}
