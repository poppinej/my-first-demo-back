package com.learn.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.repository.KnowledgeStore;
import com.learn.app.service.ChromaKnowledgeVectorIndex;
import com.learn.app.service.DefaultKnowledgeIndexer;
import com.learn.app.service.GuardedKnowledgeRetriever;
import com.learn.app.service.KnowledgeIndexer;
import com.learn.app.service.KnowledgeRetriever;
import com.learn.app.service.KnowledgeVectorIndex;
import com.learn.app.service.VectorKnowledgeRetriever;
import java.util.List;
import org.springframework.ai.chroma.vectorstore.ChromaApi;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.chroma.autoconfigure.ChromaApiProperties;
import org.springframework.ai.vectorstore.chroma.autoconfigure.ChromaVectorStoreProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 知识库检索增强（RAG）装配：{@code app.assistant.rag-enabled=true}（缺省）时装配 Chroma
 * 客户端、向量索引、索引同步与带超时守卫的检索器；{@code false} 时只装配空实现，不连接 Chroma（ADR-0014）。
 *
 * <p>不使用 Spring AI 的 Chroma 自动配置（{@code application.yml} 已排除）：其 {@code getCollection}
 * 对集合不存在的错误文案判断有误，集合未创建时启动即失败；改由 {@link ChromaKnowledgeVectorIndex} 首次使用时懒初始化。
 */
@Configuration
@EnableConfigurationProperties({ChromaApiProperties.class, ChromaVectorStoreProperties.class})
public class AssistantRagConfig {

    private static final int CONNECT_TIMEOUT_MILLIS = 2_000;
    private static final int READ_TIMEOUT_MILLIS = 5_000;

    /** Chroma HTTP 客户端：独立 RestClient.Builder，连接超时 2s、读取超时 5s，可选 key-token 或 basic auth。 */
    @Bean
    @ConditionalOnProperty(
            prefix = "app.assistant",
            name = "rag-enabled",
            havingValue = "true",
            matchIfMissing = true)
    public ChromaApi chromaApi(ChromaApiProperties properties, ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        requestFactory.setReadTimeout(READ_TIMEOUT_MILLIS);
        ChromaApi chromaApi =
                ChromaApi.builder()
                        .baseUrl(baseUrl(properties))
                        .restClientBuilder(RestClient.builder().requestFactory(requestFactory))
                        .objectMapper(objectMapper)
                        .build();
        String keyToken = properties.getKeyToken();
        if (keyToken != null && !keyToken.isBlank()) {
            return chromaApi.withKeyToken(keyToken);
        }
        String username = properties.getUsername();
        if (username != null && !username.isBlank()) {
            String password = properties.getPassword();
            return chromaApi.withBasicAuthCredentials(username, password == null ? "" : password);
        }
        return chromaApi;
    }

    /** 向量索引适配器：集合在首次使用时懒初始化（createCollection 优先、getCollection 确认）。 */
    @Bean
    @ConditionalOnProperty(
            prefix = "app.assistant",
            name = "rag-enabled",
            havingValue = "true",
            matchIfMissing = true)
    public KnowledgeVectorIndex knowledgeVectorIndex(
            ChromaApi chromaApi,
            ChromaVectorStoreProperties properties,
            EmbeddingModel embeddingModel) {
        return new ChromaKnowledgeVectorIndex(chromaApi, properties, embeddingModel);
    }

    /** 索引同步：应用启动完成后全量对齐公开内容，帖子写路径按需增量刷新。 */
    @Bean
    @ConditionalOnProperty(
            prefix = "app.assistant",
            name = "rag-enabled",
            havingValue = "true",
            matchIfMissing = true)
    public KnowledgeIndexer knowledgeIndexer(KnowledgeStore store, KnowledgeVectorIndex index) {
        return new DefaultKnowledgeIndexer(store, index);
    }

    /** 检索器：超时守卫装饰向量检索；bean 销毁时关闭其 2 线程守护线程池。 */
    @Bean(destroyMethod = "shutdownNow")
    @ConditionalOnProperty(
            prefix = "app.assistant",
            name = "rag-enabled",
            havingValue = "true",
            matchIfMissing = true)
    public GuardedKnowledgeRetriever knowledgeRetriever(
            KnowledgeVectorIndex index, KnowledgeStore store, AssistantProperties properties) {
        return new GuardedKnowledgeRetriever(
                new VectorKnowledgeRetriever(index, store, properties));
    }

    /** RAG 关闭时的索引同步空实现：帖子写路径照常调用，不做任何事、不连 Chroma。 */
    @Bean
    @ConditionalOnProperty(prefix = "app.assistant", name = "rag-enabled", havingValue = "false")
    @ConditionalOnMissingBean(KnowledgeIndexer.class)
    public KnowledgeIndexer noopKnowledgeIndexer() {
        return new KnowledgeIndexer() {
            @Override
            public void reconcile() {}

            @Override
            public void refreshPost(long postId) {}
        };
    }

    /** RAG 关闭时的检索器空实现：始终返回空列表，聊天回到无资料块行为。 */
    @Bean
    @ConditionalOnProperty(prefix = "app.assistant", name = "rag-enabled", havingValue = "false")
    @ConditionalOnMissingBean(KnowledgeRetriever.class)
    public KnowledgeRetriever noopKnowledgeRetriever() {
        return windowMessages -> List.of();
    }

    private static String baseUrl(ChromaApiProperties properties) {
        String host = properties.getHost() == null ? "" : properties.getHost();
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        return host + ":" + properties.getPort();
    }
}
