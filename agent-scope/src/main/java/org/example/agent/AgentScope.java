package org.example.agent;

import cn.hutool.core.bean.BeanUtil;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.embedding.EmbeddingModel;
import io.agentscope.core.embedding.EmbeddingResponse;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ThinkingBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.Model;
import io.agentscope.core.skill.repository.AgentSkillRepository;
import io.agentscope.core.skill.repository.ClasspathSkillRepository;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.MemoryConfig;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import org.example.constant.ConstantUtil;

import java.io.File;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class AgentScope {

    public static void agentScope() {

        Model model = ConstantUtil.llm();

        // 编程式注册工具：直接 new Tool()，不依赖 @Tool 注解
        Toolkit toolkit = new Toolkit();
        toolkit.registerAgentTool(new ToolProxy(new Tool()));
        List<AgentTool> agentTools = AgentMcp.mcpClient();
        for (AgentTool mcp : agentTools) {
            toolkit.registerAgentTool(new ToolProxy(mcp));
        }
        List<AgentSkillRepository> skill = new ArrayList<>();
        try {
            skill.add(new SkillProxy(new ClasspathSkillRepository("skill")));
        } catch (Exception e) {
            System.out.println("错误");
        }

        HarnessAgent agent = HarnessAgent.builder()
                .name("note-taker")
                .sysPrompt("你是读取skill技能助手")
                .model(model)
                .maxIters(2)
                .enableLongTermMemory()
                .toolkit(toolkit)   // 注册统一工具注册表里的工具
                .workspace(Paths.get("workspace"))
                .compaction(CompactionConfig.builder()
                        .triggerMessages(30)
                        .keepMessages(10)
                        .build())
                .memory(MemoryConfig.builder()
                        .build())
                .skillRepositories(skill)
                .build();
        ContextModel contextModel = new ContextModel();
        contextModel.setAge("20");
        contextModel.setName("age");
        contextModel.setUserId("admin");

        // 调用 Agent 时把 token id 等上下文参数放进去，工具里可以拿到（大模型看不到）
        RuntimeContext ctx = RuntimeContext.builder()
                .sessionId("note-" + java.util.UUID.randomUUID())
                .putAll(BeanUtil.beanToMap(contextModel))
                .build();

        System.out.println("\n=== 演示二：流式输出 ===");
        System.out.print("[agent] ");

        // 关键改动：把对话内容换成包含“可长期记住的事实”
        agent.streamEvents(List.of(new UserMessage("员工手册")), ctx)
                .doOnNext(event -> {
                    if (event.getType() == AgentEventType.THINKING_BLOCK_DELTA) {
                        System.out.println("\n[thinking] " + ((ThinkingBlockDeltaEvent) event).getDelta());
                    } else if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                        System.out.println("\n[text] " + ((TextBlockDeltaEvent) event).getDelta());
                    } else if (event.getType() == AgentEventType.TOOL_CALL_START) {
                        System.out.println("\n[tool] " + ((ToolCallStartEvent) event).getToolCallName());
                    }
                })
                .blockLast();
        System.out.println("[end] ");
    }

    public static void agentEmbedding() {
        String text = "向量检索示例";

        EmbeddingModel model = ConstantUtil.embedding();
        try {
            EmbeddingResponse response = model.embed(TextBlock.builder()
                            .text(text)
                            .build())
                    .block();
            if (response == null) {
                System.out.println("向量计算失败");
                return;
            }
            double[] vector = response.getEmbedding();

            float[] floatVector = new float[vector.length];
            for (int i = 0; i < vector.length; i++) {
                floatVector[i] = (float) vector[i];
            }
            Embedding embedding = Embedding.from(floatVector);
            TextSegment segment = TextSegment.from(text);

            // 关键改动：文件存在则先加载，再追加，避免覆盖旧数据
            InMemoryEmbeddingStore<TextSegment> store;
            File file = new File(ConstantUtil.FILE_PATH);
            if (file.exists()) {
                store = InMemoryEmbeddingStore.fromFile(ConstantUtil.FILE_PATH);
            } else {
                store = new InMemoryEmbeddingStore<>();
            }

            store.add(embedding, segment);
            store.serializeToFile(ConstantUtil.FILE_PATH);

            System.out.println("[langchain4j] 向量已追加保存到: " + ConstantUtil.FILE_PATH);

        } catch (Exception e) {
            System.out.println("保存异常");
            e.printStackTrace();
        }
    }

    public static void agentSearch(String queryText) {
        File file = new File(ConstantUtil.FILE_PATH);
        if (!file.exists()) {
            System.out.println("向量库文件不存在，请先执行 agentEmbedding 保存数据");
            return;
        }

        EmbeddingModel model = ConstantUtil.embedding();

        try {
            EmbeddingResponse response = model.embed(TextBlock.builder()
                            .text(queryText)
                            .build())
                    .block();
            if (response == null) {
                System.out.println("查询向量计算失败");
                return;
            }
            double[] queryVector = response.getEmbedding();
            float[] floatQuery = new float[queryVector.length];
            for (int i = 0; i < queryVector.length; i++) {
                floatQuery[i] = (float) queryVector[i];
            }
            Embedding queryEmbedding = Embedding.from(floatQuery);

            // 从文件加载向量库
            InMemoryEmbeddingStore<TextSegment> store = InMemoryEmbeddingStore.fromFile(ConstantUtil.FILE_PATH);

            EmbeddingSearchRequest request = EmbeddingSearchRequest.builder()
                    .queryEmbedding(queryEmbedding)
                    .maxResults(3)
                    .minScore(0.5)   // 阈值需根据你的模型实际分数调整，不设则默认 0，会返回不相关结果
                    .build();

            EmbeddingSearchResult<TextSegment> result = store.search(request);

            System.out.println("[langchain4j] 查询: " + queryText + "，命中 " + result.matches()
                    .size() + " 条");
            for (EmbeddingMatch<TextSegment> match : result.matches()) {
                System.out.printf("  分数=%.4f, 文本=%s%n", match.score(),
                        match.embedded() != null ? match.embedded()
                                .text() : "(空)");
            }

        } catch (Exception e) {
            System.out.println("搜索异常");
            e.printStackTrace();
        }
    }

}
