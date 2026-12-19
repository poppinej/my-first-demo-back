package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收长文档切分：≤1000 token 原文单块；>1000 token 按 CL100K_BASE 窗口切块，步长 900（重叠 100 token）。 */
class KnowledgeChunkerTest {

    private static final Encoding ENCODING =
            Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);

    @Test
    @DisplayName("常量与设计一致：窗口 1000 token、重叠 100 token")
    void constantsMatchDesign() {
        assertThat(KnowledgeChunker.CHUNK_SIZE_TOKENS).isEqualTo(1000);
        assertThat(KnowledgeChunker.CHUNK_OVERLAP_TOKENS).isEqualTo(100);
    }

    @Test
    @DisplayName("不超过 1000 token 的文本返回原文单块；空白与 null 返回空列表")
    void shortTextReturnsOriginalAsSingleChunk() {
        String text = "故宫博物院位于北京，开放时间 08:30-17:00。".repeat(10);
        assertThat(ENCODING.countTokensOrdinary(text)).isLessThanOrEqualTo(1000);

        assertThat(KnowledgeChunker.chunk(text)).containsExactly(text);

        assertThat(KnowledgeChunker.chunk(null)).isEmpty();
        assertThat(KnowledgeChunker.chunk("")).isEmpty();
        assertThat(KnowledgeChunker.chunk(" \n\t ")).isEmpty();
    }

    @Test
    @DisplayName("恰好 1000 token 的文本仍作为原文单块返回")
    void exactlyChunkSizeTokensReturnsOriginalAsSingleChunk() {
        IntArrayList tokens = ENCODING.encodeOrdinary("travel ".repeat(1200));
        assertThat(tokens.size()).isGreaterThan(1000);
        String text = ENCODING.decode(slice(tokens, 0, 1000));
        assertThat(ENCODING.countTokensOrdinary(text)).isEqualTo(1000);

        assertThat(KnowledgeChunker.chunk(text)).containsExactly(text);
    }

    @Test
    @DisplayName("超过 1000 token：按 1000 窗口、900 步长切块，每块 ≤1000 token，相邻块重叠 100 token，首末覆盖全文")
    void longTextSplitsIntoOverlappingTokenWindows() {
        String text = "故宫博物院位于北京，开放时间 08:30-17:00。".repeat(100);
        IntArrayList tokens = ENCODING.encodeOrdinary(text);
        int total = tokens.size();
        assertThat(total).isGreaterThan(2000);

        List<Integer> starts = new ArrayList<>();
        for (int start = 0;
                ;
                start +=
                        KnowledgeChunker.CHUNK_SIZE_TOKENS
                                - KnowledgeChunker.CHUNK_OVERLAP_TOKENS) {
            starts.add(start);
            if (start + KnowledgeChunker.CHUNK_SIZE_TOKENS >= total) {
                break;
            }
        }
        assertThat(starts).containsExactly(0, 900, 1800);

        List<String> chunks = KnowledgeChunker.chunk(text);

        assertThat(chunks).hasSize(starts.size());
        for (int i = 0; i < starts.size(); i++) {
            int start = starts.get(i);
            int end = Math.min(start + KnowledgeChunker.CHUNK_SIZE_TOKENS, total);
            String expected = ENCODING.decode(slice(tokens, start, end));
            assertThat(chunks.get(i)).isEqualTo(expected);
            assertThat(ENCODING.countTokensOrdinary(chunks.get(i))).isLessThanOrEqualTo(1000);
        }
        assertThat(ENCODING.countTokensOrdinary(chunks.get(0))).isEqualTo(1000);
        assertThat(ENCODING.countTokensOrdinary(chunks.get(2))).isEqualTo(600);

        // 相邻块共享 100 token 重叠：前块结尾与后块开头为同一段文本
        for (int i = 0; i + 1 < starts.size(); i++) {
            int overlapStart = starts.get(i) + 900;
            int overlapEnd = starts.get(i) + 1000;
            String overlap = ENCODING.decode(slice(tokens, overlapStart, overlapEnd));
            assertThat(overlap).isNotBlank();
            assertThat(chunks.get(i)).endsWith(overlap);
            assertThat(chunks.get(i + 1)).startsWith(overlap);
        }

        // 首块覆盖开头、末块覆盖结尾，跨块边界文本不丢失
        assertThat(text).startsWith(chunks.get(0));
        assertThat(text).endsWith(chunks.get(chunks.size() - 1));
        assertThat(chunks.get(0)).contains("故宫博物院");
        assertThat(chunks.get(chunks.size() - 1)).contains("08:30-17:00");
    }

    @Test
    @DisplayName("末尾不足 1000 token 的余量作为最后一块，且与上一块保留重叠")
    void trailingRemainderFormsLastChunkWithOverlap() {
        String text = "travel ".repeat(1300);
        IntArrayList tokens = ENCODING.encodeOrdinary(text);
        int total = tokens.size();
        assertThat(total).isBetween(1001, 2000);

        List<String> chunks = KnowledgeChunker.chunk(text);

        assertThat(chunks).hasSize(2);
        String overlap = ENCODING.decode(slice(tokens, 900, 1000));
        assertThat(chunks.get(0)).endsWith(overlap);
        assertThat(chunks.get(1)).startsWith(overlap);
        assertThat(chunks.get(1)).endsWith(ENCODING.decode(slice(tokens, 900, total)).substring(0));
        assertThat(ENCODING.countTokensOrdinary(chunks.get(1))).isEqualTo(total - 900);
        assertThat(text).endsWith(chunks.get(1));
    }

    private static IntArrayList slice(IntArrayList tokens, int from, int to) {
        IntArrayList result = new IntArrayList();
        for (int i = from; i < to; i++) {
            result.add(tokens.get(i));
        }
        return result;
    }
}
