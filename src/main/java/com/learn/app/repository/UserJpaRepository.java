package com.learn.app.repository;

import com.learn.app.entity.UserEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 账号表的 Spring Data 入口，只由 {@link JpaUserStore} 使用。
 *
 * <p>{@code findByEmail} 不过滤 {@code deleted_at}：宽限期内的删除与重建流程必须能看到已删除账号，否则会把重复注册交给唯一约束去挡。
 */
public interface UserJpaRepository extends JpaRepository<UserEntity, Long> {

    Optional<UserEntity> findByEmail(String email);
}
