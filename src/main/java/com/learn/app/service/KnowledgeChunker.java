package com.learn.app.service;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;
import java.util.ArrayList;
import java.util.List;

/**
 * 知识文档切分器：按 {@code CL100K_BASE} token 窗口切块，窗口 1000 token、步长 900 token（相邻块重叠 100 token）。
 *
 * <p>不超过窗口的文本原样作为单块返回；超长文本先编码为 token 序列，再按窗口切片解码回文本，保证每块不超过 1000 token 且相邻块保留重叠上下文。
 */
public final class KnowledgeChunker {

    /** 单块最大 token 数（含）。 */
    public static final int CHUNK_SIZE_TOKENS = 1000;

    /** 相邻块重叠 token 数；步长 = 窗口 - 重叠 = 900。 */
    public static final int CHUNK_OVERLAP_TOKENS = 100;

    private static final Encoding ENCODING =
            Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);

    private KnowledgeChunker() {}

    /**
     * 将文本切成 token 窗口块。
     *
     * @param text 待切分文本；{@code null} 或纯空白返回空列表
     * @return 按出现顺序排列的文本块；不超过 1000 token 时返回原文单块
     */
    public static List<String> chunk(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        IntArrayList tokens = ENCODING.encodeOrdinary(text);
        int total = tokens.size();
        if (total <= CHUNK_SIZE_TOKENS) {
            return List.of(text);
        }
        int step = CHUNK_SIZE_TOKENS - CHUNK_OVERLAP_TOKENS;
        List<String> chunks = new ArrayList<>();
        for (int start = 0; ; start += step) {
            int end = Math.min(start + CHUNK_SIZE_TOKENS, total);
            IntArrayList window = new IntArrayList();
            for (int i = start; i < end; i++) {
                window.add(tokens.get(i));
            }
            chunks.add(ENCODING.decode(window));
            if (start + CHUNK_SIZE_TOKENS >= total) {
                break;
            }
        }
        return List.copyOf(chunks);
    }
}
