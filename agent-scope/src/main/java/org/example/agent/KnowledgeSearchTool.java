package org.example.agent;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import io.agentscope.core.embedding.EmbeddingModel;
import io.agentscope.core.embedding.EmbeddingResponse;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.ToolCallParam;
import org.example.constant.ConstantUtil;
import reactor.core.publisher.Mono;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库检索工具：给检索子 Agent 调用，从向量库里找出相关资料。
 *
 * <p>用编程式 AgentTool 实现（和你的 Tool 一样，不依赖 @Tool 注解），
 * 逻辑来自你原来的 AgentScope.agentSearch，改成返回文本供大模型使用。
 */
public class KnowledgeSearchTool implements AgentTool {

    @Override
    public String getName() {
        return "knowledge_search";
    }

    @Override
    public String getDescription() {
        return "从企业知识库检索与问题相关的资料。当需要回答员工手册、规章制度类问题时使用。";
    }

    @Override
    public Map<String, Object> getParameters() {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("type", "string");
        query.put("description", "要检索的问题或关键词");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("query", query);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("query"));
        return schema;
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        Map<String, Object> input = param.getInput() == null ? Map.of() : param.getInput();
        Object raw = input.get("query");
        String query = raw == null ? "" : raw.toString();

        // 兜底：任何异常都要转成"正常的工具结果"返回，绝不能让异常直接抛出。
        // 否则框架的 journal 只记下 tool/dispatch 而没有 action/end，
        // 下次运行同一个 sessionId 时会触发
        // JournalException: Explicit reconciliation required for unknown tool outcomes
        String searchResult;
        try {
            searchResult = doSearch(query);
        } catch (Exception e) {
            searchResult = "知识库检索失败：" + e.getClass()
                    .getSimpleName() + " - " + (e.getMessage() == null ? "" : e.getMessage());
        }
        return Mono.just(ToolResultBlock.builder()
                .output(TextBlock.builder()
                        .text(searchResult)
                        .build())
                .build());
    }

    /**
     * 复用你 agentSearch 的检索逻辑，返回拼接好的文本。
     */
    private String doSearch(String query) {
        File file = new File(ConstantUtil.FILE_PATH);
        if (!file.exists()) {
            return "知识库未初始化，请先执行 AgentScope.agentEmbedding() 入库";
        }

        EmbeddingModel model = ConstantUtil.embedding();

        EmbeddingResponse response = model.embed(TextBlock.builder()
                        .text(query)
                        .build())
                .block();
        if (response == null) {
            return "问题向量化失败";
        }

        double[] vector = response.getEmbedding();
        float[] floatVector = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            floatVector[i] = (float) vector[i];
        }

        InMemoryEmbeddingStore<TextSegment> store = InMemoryEmbeddingStore.fromFile(ConstantUtil.FILE_PATH);

        EmbeddingSearchRequest request = EmbeddingSearchRequest.builder()
                .queryEmbedding(Embedding.from(floatVector))
                .maxResults(3)
                .minScore(0.5)
                .build();

        EmbeddingSearchResult<TextSegment> result = store.search(request);
        if (result.matches()
                .isEmpty()) {
            return "未检索到相关资料";
        }
        List<EmbeddingMatch<TextSegment>> matches = result.matches();
        List<String> textList = new ArrayList<>();
        for (EmbeddingMatch<TextSegment> embedding : matches) {
            textList.add(embedding.embedded()
                    .text());
        }
        return String.join("\n\n---\n\n", textList);
    }


}
