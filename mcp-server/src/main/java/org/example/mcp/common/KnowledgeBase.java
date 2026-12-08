package org.example.mcp.common;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从 classpath 下的 knowledge-base.md 加载员工手册，按段落做关键词检索。
 * 纯文本实现，不依赖向量库，保证 MCP Server 开箱即跑。
 */
public final class KnowledgeBase {

    private static final String RESOURCE = "/knowledge-base.md";
    private final Map<String, String> sections = new LinkedHashMap<>();

    public KnowledgeBase() {
        load();
    }

    private void load() {
        String text;
        try (InputStream in = KnowledgeBase.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("找不到知识库资源: " + RESOURCE);
            }
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取知识库失败", e);
        }

        String currentTitle = null;
        StringBuilder body = new StringBuilder();
        for (String line : text.split("\\R")) {
            if (line.startsWith("## ")) {
                if (currentTitle != null) {
                    sections.put(currentTitle, body.toString().trim());
                }
                currentTitle = line.substring(3).trim();
                body.setLength(0);
            } else if (currentTitle != null) {
                body.append(line).append('\n');
            }
        }
        if (currentTitle != null) {
            sections.put(currentTitle, body.toString().trim());
        }
    }

    /** 按关键词检索：对每个段落统计命中数，按命中数降序返回。 */
    public String search(String query, int limit) {
        if (query == null || query.isBlank()) {
            return "请提供检索关键词";
        }

        List<String> tokens = new ArrayList<>();
        for (char c : query.toCharArray()) {
            if (!Character.isWhitespace(c) && !isPunctuation(c)) {
                tokens.add(String.valueOf(c).toLowerCase());
            }
        }

        List<Map.Entry<String, Integer>> scored = new ArrayList<>();
        for (Map.Entry<String, String> entry : sections.entrySet()) {
            String content = entry.getKey() + entry.getValue();
            int hits = 0;
            for (String token : tokens) {
                if (content.toLowerCase().contains(token)) {
                    hits++;
                }
            }
            if (hits > 0) {
                scored.add(Map.entry(entry.getKey(), hits));
            }
        }

        if (scored.isEmpty()) {
            return "知识库中没有相关信息：" + query;
        }

        scored.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Map.Entry<String, Integer> hit : scored) {
            if (count++ >= limit) {
                break;
            }
            sb.append("【").append(hit.getKey()).append("】\n")
                    .append(sections.get(hit.getKey())).append('\n');
        }
        return sb.toString().trim();
    }

    /** 返回所有条目标题。 */
    public String listTopics() {
        return String.join("、", sections.keySet());
    }

    private static boolean isPunctuation(char c) {
        return c == '，' || c == '。' || c == '？' || c == '！' || c == '、'
                || c == ':' || c == ',' || c == '.' || c == '?';
    }
}
