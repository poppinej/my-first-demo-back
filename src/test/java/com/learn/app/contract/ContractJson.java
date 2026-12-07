package com.learn.app.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 把契约 JSON 规范化为稳定文本：键递归排序、两空格缩进、末尾换行。
 *
 * <p>springdoc 输出的路径与 schema 顺序依赖内部 Map 迭代顺序，直接逐字节比对会在不同 JVM 运行间抖动。规范化后 才可提交、可 diff。
 */
final class ContractJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ContractJson() {}

    static String canonical(String raw) throws Exception {
        ObjectNode sorted = (ObjectNode) sort(MAPPER.readTree(raw));
        String text =
                MAPPER.writerWithDefaultPrettyPrinter()
                        .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                        .writeValueAsString(sorted);

        return text.endsWith("\n") ? text : text + "\n";
    }

    private static JsonNode sort(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = MAPPER.createObjectNode();
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            Collections.sort(names);
            for (String name : names) {
                sorted.set(name, sort(node.get(name)));
            }
            return sorted;
        }

        if (node.isArray()) {
            ArrayNode sorted = MAPPER.createArrayNode();
            node.forEach(item -> sorted.add(sort(item)));
            return sorted;
        }

        return node;
    }
}
