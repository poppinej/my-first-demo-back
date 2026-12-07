package com.learn.app.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 验收 api-contract：提交的契约快照必须与当前实现一致。
 *
 * <p>三种模式：
 *
 * <ul>
 *   <li>默认：比对，不一致即失败；
 *   <li>{@code -DapiDoc.write=true}：重写快照（由 {@code .harness/scripts/sync-api-contract.mjs} 调用）；
 *   <li>{@code -DapiDoc.skip=true}：只验证契约可生成，供后端仓库单独构建时使用。
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiContractSnapshotTest {

    private static final String SNAPSHOT_PROPERTY = "apiDoc.snapshot";
    private static final String DEFAULT_SNAPSHOT = "../docs/api/openapi.json";

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("提交的契约快照与当前实现一致")
    void committedSnapshotMatchesImplementation() throws Exception {
        String canonical = ContractJson.canonical(currentDocument());
        Path snapshot = snapshotPath();

        if (Boolean.getBoolean("apiDoc.skip")) {
            assertThat(canonical).isNotBlank();
            return;
        }

        if (Boolean.getBoolean("apiDoc.write")) {
            Files.createDirectories(snapshot.toAbsolutePath().getParent());
            Files.writeString(snapshot, canonical, StandardCharsets.UTF_8);
            return;
        }

        assertThat(Files.exists(snapshot))
                .withFailMessage(
                        "契约快照缺失：%s（执行 node .harness/scripts/sync-api-contract.mjs 生成）",
                        snapshot.toAbsolutePath())
                .isTrue();

        String before = Files.readString(snapshot, StandardCharsets.UTF_8);

        assertThat(canonical)
                .withFailMessage("契约快照已落后于实现，执行 node .harness/scripts/sync-api-contract.mjs 重新生成")
                .isEqualTo(before);

        assertThat(Files.readString(snapshot, StandardCharsets.UTF_8))
                .as("比对模式不得写入快照")
                .isEqualTo(before);
    }

    private String currentDocument() throws Exception {
        return mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private Path snapshotPath() {
        return Path.of(System.getProperty(SNAPSHOT_PROPERTY, DEFAULT_SNAPSHOT));
    }
}
