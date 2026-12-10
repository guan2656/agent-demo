package org.example.agent;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.subagent.SubagentDeclaration;
import io.agentscope.harness.agent.tool.AgentSpawnTool;
import org.example.constant.ConstantUtil;

import java.nio.file.Paths;
import java.util.List;

/**
 * 用 AgentScope 2.x 原生子 Agent 编排实现的 RAG 工作流。
 *
 * <p>主 Agent（编排者）接收用户问题后，通过 agent_spawn 依次委派：
 * <ol>
 *   <li>retriever 子 Agent：调用 knowledge_search 工具检索知识库；</li>
 *   <li>answerer 子 Agent：只根据检索到的资料生成回答。</li>
 * </ol>
 * 子 Agent 跑在独立上下文里，主对话保持干净；RuntimeContext 强制同步，
 * 保证编排顺序是「先检索、后回答」。
 *
 * <p>直接用本机 Ollama，不需要 DashScope API Key。
 */
public class AgentWorkflow {

    /** 编排者系统提示：明确规定委派顺序和资料使用规则。 */
    private static final String ORCHESTRATOR_PROMPT = """
            你是知识库问答的编排者。收到用户问题后，必须严格按以下步骤处理：

            1. 先用 agent_spawn 调用 retriever 子 agent（agent_id="retriever"），
               task 里原样带上用户问题，让它检索知识库。
            2. 拿到 retriever 返回的资料后，用 agent_spawn 调用 answerer 子 agent
               （agent_id="answerer"），task 里带上「用户问题 + 检索到的资料」。
            3. 把 answerer 的回答原样作为最终答案输出，不要自己改写或补充。

            规则：
            - 禁止跳过检索直接回答；资料不足时让 answerer 说明"知识库中没有相关信息"。
            - 每次 spawn 都用同步方式（timeout_seconds 设为 60）。
            - 你只负责编排和转发，不亲自回答知识库问题。
            """;

    /** 检索子 Agent 的 prompt：只做检索，原样返回资料。 */
    private static final String RETRIEVER_PROMPT = """
            你是知识库检索助手。收到问题后，调用 knowledge_search 工具检索资料，
            把工具返回的原文完整返回给调用方。不要总结、不要回答问题、不要加水印式客套话。
            如果工具说没检索到，就原样返回该提示。
            """;

    /** 回答子 Agent 的 prompt：只根据给定资料回答。 */
    private static final String ANSWERER_PROMPT = """
            你是企业知识助手。你会收到「用户问题」和「参考资料」。
            严格根据参考资料回答问题；资料里没有的内容，明确说"知识库中没有相关信息"，
            不要编造、不要引入外部知识。回答要简洁、分点。
            """;

    public static void agentFlow() {
//         强制同步：覆盖子 Agent 可能传的异步参数，保证「先检索后回答」的顺序
        // sessionId 每次运行都不同，避免读到上次中断残留的 journal（悬空工具调用会触发
        // JournalException: Explicit reconciliation required for unknown tool outcomes）
        String sessionId = "workflow-" + java.util.UUID.randomUUID();
        RuntimeContext ctx = RuntimeContext.builder()
                .sessionId(sessionId)
                .put(AgentSpawnTool.CTX_FORCE_SYNC, true)
                .put(AgentSpawnTool.CTX_FORCE_SYNC_TIMEOUT_SECONDS, 120)
                .build();

        String question = "年假最多可以结转多少天？";
        HarnessAgent orchestrator = buildOrchestrator();
        System.out.println("=== 编排过程 ===");
        StringBuilder answer = new StringBuilder();
        orchestrator.streamEvents(List.of(new UserMessage(question)), ctx)
                .doOnNext(event -> {
                    if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                        String delta = ((TextBlockDeltaEvent) event).getDelta();
                        answer.append(delta);
                        System.out.print(delta);
                    } else if (event.getType() == AgentEventType.TOOL_CALL_START) {
                        System.out.println("\n[编排] 调用 "
                                + ((ToolCallStartEvent) event).getToolCallName());
                    }
                })
                .blockLast();

        System.out.println("\n\n=== 最终答案 ===");
        System.out.println(answer);

    }

    private static HarnessAgent buildOrchestrator() {
        Model model = ConstantUtil.llm();


        Toolkit toolkit = new Toolkit();
        toolkit.registerAgentTool(new ToolProxy(new KnowledgeSearchTool()));
        return HarnessAgent.builder()
                .name("rag-orchestrator")
                .sysPrompt(ORCHESTRATOR_PROMPT)
                .model(model)
                .maxIters(6)
                .disableFilesystemTools()   // 关掉 read/glob/grep/list/write
                .disableShellTool()         // 关掉 execute
                .disableWebTools()          // 关掉 web_fetch/web_search
                .workspace(Paths.get("workspace"))

                // 子 Agent 1：检索专家，自带 knowledge_search 工具
                // 注意：subagentFactory 重载里 declaration 只提供 name/description，
                // steps/workspace 等构建配置要写在 factory 里（框架会忽略 declaration 的这些字段）
                .subagentFactory(
                        SubagentDeclaration.builder()
                                .name("retriever")
                                .description("知识库检索专家。需要查员工手册、规章制度时调用它。"
                                        + "它只返回检索到的原文，不回答问题。")
                                .build(),
                        parentRc -> HarnessAgent.builder()
                                .name("retriever")
                                .sysPrompt(RETRIEVER_PROMPT)
                                .model(model)
                                .toolkit(toolkit)
                                .workspace(Paths.get("workspace/retriever"))
                                .maxIters(4)
                                .build())

                // 子 Agent 2：回答专家，不挂任何知识库工具，只能基于传入资料回答
                .subagentFactory(
                        SubagentDeclaration.builder()
                                .name("answerer")
                                .description("知识问答专家。拿到检索到的资料后，"
                                        + "根据资料生成最终回答。")
                                .build(),
                        parentRc -> HarnessAgent.builder()
                                .name("answerer")
                                .sysPrompt(ANSWERER_PROMPT)
                                .model(model)
                                .workspace(Paths.get("workspace/answerer"))
                                .maxIters(3)
                                .build())
                .build();
    }


}
