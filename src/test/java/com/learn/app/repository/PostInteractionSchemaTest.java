package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收三张互动表的库级约束：五列公共字段齐备，"一人一票 / 一人一收"由唯一键拒绝重复，枚举与正文长度由 CHECK 拒绝越界。
 *
 * <p>用 {@link JdbcTemplate} 直接写库而不是走实体：本组只验证迁移脚本，实体与 store 在后续批次才出现，这样约束是否成立不依赖应用层实现。
 *
 * <p>唯一键必须写在迁移里：{@code ddl-auto=validate} 下 JPA 的 {@code @Table(uniqueConstraints = ...)} 不产生 DDL。
 */
@SpringBootTest
class PostInteractionSchemaTest {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("三张互动表都含五列公共字段")
    void interactionTablesCarryAuditColumns() {
        for (String table : List.of("post_comments", "post_votes", "post_collects")) {
            List<String> columns = columnsOf(table);

            assertThat(columns)
                    .as("%s 的列集合", table)
                    .contains("id", "created_at", "updated_at", "deleted_at", "version");
        }
    }

    @Test
    @DisplayName("同一账号对同一帖子只能有一条投票")
    void postVotesRejectsDuplicatePair() {
        insertVote(7001L, 9001L, 9002L, "up");

        assertThatThrownBy(() -> insertVote(7002L, 9001L, 9002L, "down"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("同一账号对同一帖子只能有一条收藏")
    void postCollectsRejectsDuplicatePair() {
        insertCollect(7101L, 9001L, 9002L);

        assertThatThrownBy(() -> insertCollect(7102L, 9001L, 9002L))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("投票取值为可读字符串且只接受 up 与 down")
    void postVotesRejectsUnknownType() {
        // CHECK 违反在 MySQL 是 error 3819 / SQLState HY000，Spring 翻译不出具体的
        // DataIntegrityViolationException，只会落到 UncategorizedSQLException（同属 DataAccessException），
        // 因此这里按“被库拒绝”加约束名断言，而不是断言某个子类。
        assertThatThrownBy(() -> insertVote(7003L, 9003L, 9004L, "like"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_post_votes_type");
    }

    @Test
    @DisplayName("评论正文长度被 CHECK 限制在 1 到 2000 之间")
    void postCommentsRejectsOverlongContent() {
        assertThatThrownBy(() -> insertComment(7203L, 9005L, 9006L, "x".repeat(2001)))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_post_comments_content_len");
    }

    private List<String> columnsOf(String table) {
        return jdbc.queryForList(
                "SELECT COLUMN_NAME FROM information_schema.columns"
                        + " WHERE table_schema = DATABASE() AND table_name = ?"
                        + " ORDER BY ORDINAL_POSITION",
                String.class,
                table);
    }

    private void insertVote(long id, long postId, long userId, String type) {
        jdbc.update(
                "INSERT INTO post_votes (id, post_id, user_id, vote_type) VALUES (?, ?, ?, ?)",
                id,
                postId,
                userId,
                type);
    }

    private void insertCollect(long id, long postId, long userId) {
        jdbc.update(
                "INSERT INTO post_collects (id, post_id, user_id) VALUES (?, ?, ?)",
                id,
                postId,
                userId);
    }

    private void insertComment(long id, long postId, long authorId, String content) {
        jdbc.update(
                "INSERT INTO post_comments (id, post_id, author_id, content) VALUES (?, ?, ?, ?)",
                id,
                postId,
                authorId,
                content);
    }
}
