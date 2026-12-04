package org.example.agent;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.map.MapUtil;
import cn.hutool.json.JSONUtil;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.ollama.OllamaChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.MemoryConfig;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;

import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AgentScope {
    public static void agentScope() {   // 加 throws
        OllamaChatModel model = OllamaChatModel.builder()
                .baseUrl("http://localhost:11434")
                .modelName("qwen2.5:3b")
                .stream(true)
                .build();

        // 编程式注册工具：直接 new Tool()，不依赖 @Tool 注解
        Toolkit toolkit = new Toolkit();
        toolkit.registerAgentTool(new Tool());
        HarnessAgent agent = HarnessAgent.builder()
                .name("note-taker")
                .sysPrompt("你是一个严格的业务助手。当 query_order 工具返回结果后，你必须立刻根据该结果直接回答用户。绝对不允许再次调用 query_order 工具。")
                .model(model)
                .maxIters(2)
                .toolkit(toolkit)   // 注册统一工具注册表里的工具
                .workspace(Paths.get(".agentscope/workspace", ".agentscope", "workspace"))
                .compaction(CompactionConfig.builder().triggerMessages(30).keepMessages(10).build())
                .memory(MemoryConfig.builder().build())
                .build();
        ContextModel contextModel = new ContextModel();
        contextModel.setAge("20");
        contextModel.setName("age");

        // 调用 Agent 时把 token id 等上下文参数放进去，工具里可以拿到（大模型看不到）
        RuntimeContext ctx = RuntimeContext.builder()
                .sessionId("1")
                .userId("2")
                .putAll(BeanUtil.beanToMap(contextModel))
                .build();

        System.out.println("\n=== 演示二：流式输出 ===");
        System.out.print("[agent] ");
        // 关键改动：把对话内容换成包含“可长期记住的事实”
        agent.streamEvents(List.of(
                new UserMessage("请记住：我叫张三，调用query_order工具查询订单")
        ), ctx).doOnNext(event -> {
            if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                System.out.print(((TextBlockDeltaEvent) event).getDelta());
            } else if (event.getType() == AgentEventType.TOOL_CALL_START) {
                System.out.println("\n[tool] " + ((ToolCallStartEvent) event).getToolCallName());
            }
        }).blockLast();
        System.out.println("[end] ");

    }
}
