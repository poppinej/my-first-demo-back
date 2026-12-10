package com.learn.app.support;

import com.learn.app.cache.RankingCache;
import com.learn.app.controller.AttractionSummaryDTO;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 排行榜缓存测试替身：内存存取，并记录 get / put 次数供断言「命中」「旁路」。 */
public class FakeRankingCache implements RankingCache {

    private final Map<String, List<AttractionSummaryDTO>> values = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private final List<String> writes = new ArrayList<>();

    @Override
    public Optional<List<AttractionSummaryDTO>> get(String key) {
        reads.add(key);
        return Optional.ofNullable(values.get(key));
    }

    @Override
    public void put(String key, List<AttractionSummaryDTO> value) {
        writes.add(key);
        values.put(key, value);
    }

    /** 预置一条缓存值，用于构造「命中」场景。 */
    public void preload(String key, List<AttractionSummaryDTO> value) {
        values.put(key, value);
    }

    /** get 调用次数：与 0 比较可断言请求是否旁路了缓存。 */
    public int readCount() {
        return reads.size();
    }

    /** put 调用次数：与 1 比较可断言未命中后是否回写。 */
    public int writeCount() {
        return writes.size();
    }

    public List<String> writtenKeys() {
        return List.copyOf(writes);
    }
}
