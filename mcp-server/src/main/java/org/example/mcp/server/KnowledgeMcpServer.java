package org.example.mcp.server;

import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.common.KnowledgeBase;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * 面向 AgentScope 2.1.0-beta2 的 MCP Server（stdio 传输）。
 *
 * <p>Client 以子进程方式启动本类（java -jar knowledge-mcp-server.jar），
 * 双方通过 stdout/stdin 交换 JSON-RPC 2.0 消息。本服务不依赖任何 LLM，
 * 只负责「描述工具 + 执行工具」。
 *
 * <p>注意：stdout 被 MCP 协议独占，所有日志必须写 stderr；本类刻意使用
 * ASCII 日志，避免 Windows 下 stderr 解码不一致产生乱码。
 */
public final class KnowledgeMcpServer {

    private final KnowledgeBase knowledgeBase = new KnowledgeBase();

    static void main(String[] args) throws InterruptedException {
        new KnowledgeMcpServer().run();
    }

    private void run() throws InterruptedException {
        McpJsonMapper jsonMapper = McpJsonMapper.getDefault();
        StdioServerTransportProvider transportProvider =
                new StdioServerTransportProvider(jsonMapper);

        McpServer.sync(transportProvider)
                .serverInfo("knowledge-mcp-server", "1.0.0")
                .instructions("Enterprise handbook knowledge MCP service: search and calculator tools")
                .tool(knowledgeSearchTool(), this::handleKnowledgeSearch)
                .tool(listTopicsTool(), (exchange, args) ->
                        textResult("Topics: " + knowledgeBase.listTopics()))
                .tool(calculatorTool(), this::handleCalculator)
                .build();

        System.err.println("[MCP Server] ready. tools=knowledge_search,list_topics,calculator");
        // stdio 消息处理在守护线程，主线程保持存活，Client 关闭连接后子进程退出
        new CountDownLatch(1).await();
    }

    // ---------- 工具定义：name / description / inputSchema ----------

    private McpSchema.Tool knowledgeSearchTool() {
        McpSchema.JsonSchema schema = new McpSchema.JsonSchema(
                "object",
                Map.of(
                        "query", Map.of("type", "string",
                                "description", "Questions or keywords, e.g. annual leave carry-over"),
                        "limit", Map.of("type", "integer",
                                "description", "Max number of results, default 3")),
                List.of("query"), null, null, null);
        return McpSchema.Tool.builder()
                .name("knowledge_search")
                .description("Search the employee handbook. Use for questions about annual leave, sick leave, travel reimbursement, overtime comp time or training budget.")
                .inputSchema(schema)
                .build();
    }

    private McpSchema.Tool listTopicsTool() {
        McpSchema.JsonSchema schema =
                new McpSchema.JsonSchema("object", Map.of(), List.of(), null, null, null);
        return McpSchema.Tool.builder()
                .name("list_topics")
                .description("List all topics available in the employee handbook. Call this first if unsure what can be searched.")
                .inputSchema(schema)
                .build();
    }

    private McpSchema.Tool calculatorTool() {
        McpSchema.JsonSchema schema = new McpSchema.JsonSchema(
                "object",
                Map.of(
                        "a", Map.of("type", "number", "description", "First number"),
                        "b", Map.of("type", "number", "description", "Second number"),
                        "op", Map.of("type", "string",
                                "description", "Operator: add/sub/mul/div")),
                List.of("a", "b", "op"), null, null, null);
        return McpSchema.Tool.builder()
                .name("calculator")
                .description("Simple arithmetic. Parameters a and b are numbers, op is add/sub/mul/div.")
                .inputSchema(schema)
                .build();
    }

    // ---------- 工具实现 ----------

    private McpSchema.CallToolResult handleKnowledgeSearch(
            McpSyncServerExchange exchange, Map<String, Object> args) {
        String query = String.valueOf(args.getOrDefault("query", ""));
        int limit = args.get("limit") instanceof Number n ? n.intValue() : 3;
        return textResult(knowledgeBase.search(query, limit));
    }

    private McpSchema.CallToolResult handleCalculator(
            McpSyncServerExchange exchange, Map<String, Object> args) {
        double a = ((Number) args.get("a")).doubleValue();
        double b = ((Number) args.get("b")).doubleValue();
        String op = String.valueOf(args.get("op"));
        double result = switch (op) {
            case "add" -> a + b;
            case "sub" -> a - b;
            case "mul" -> a * b;
            case "div" -> a / b;
            default -> throw new IllegalArgumentException("Unsupported operator: " + op);
        };
        return textResult("Result: " + result);
    }

    /** MCP 工具返回值是 content 列表，文本用 TextContent 承载。 */
    private static McpSchema.CallToolResult textResult(String text) {
        return McpSchema.CallToolResult.builder()
                .content(List.of(new McpSchema.TextContent(text)))
                .isError(false)
                .build();
    }
}
