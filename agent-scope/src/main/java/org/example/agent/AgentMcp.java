package org.example.agent;

import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.mcp.McpClientBuilder;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.agentscope.core.tool.mcp.McpTool;
import io.modelcontextprotocol.spec.McpSchema;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 连接 MCP Server，并把远端工具转换成 AgentScope 的 AgentTool（McpTool）。
 *
 * <p>McpClientWrapper 按名称存在 Map 中，便于同时管理多个 MCP Server；
 * 客户端必须保持存活，工具调用时还要通过它走 MCP 协议。
 */
public class AgentMcp {

    private static final String DEFAULT_CLIENT_NAME = "knowledge-mcp";

    /** name -> MCP 客户端连接。 */
    private static final Map<String, McpClientWrapper> CLIENTS = new ConcurrentHashMap<>();

    private static boolean shutdownHookRegistered = false;

    /** 返回所有 MCP 客户端的工具，统一转换成 AgentTool。 */
    public static synchronized List<AgentTool> mcpClient() {
        if (!CLIENTS.containsKey(DEFAULT_CLIENT_NAME)) {
            registerDefaultClient();
        }

        List<AgentTool> agentTools = new ArrayList<>();
        for (McpClientWrapper client : CLIENTS.values()) {
            agentTools.addAll(toAgentTools(client));
        }
        return agentTools;
    }

    /** 按名称取已注册的 MCP 客户端。 */
    public static McpClientWrapper getClient(String name) {
        return CLIENTS.get(name);
    }

    /** 注册额外的 MCP Server（同名则复用已有连接）。 */
    public static synchronized McpClientWrapper registerClient(String name, String serverJar) {
        McpClientWrapper existing = CLIENTS.get(name);
        if (existing != null) {
            return existing;
        }

        List<String> serverArgs = List.of("-Dfile.encoding=UTF-8", "-jar", serverJar);
        McpClientWrapper client = McpClientBuilder.create(name)
                .stdioTransport("java", serverArgs, Map.of())
                .buildAsync()
                .block();
        if (client == null) {
            throw new IllegalStateException("MCP 客户端创建失败: " + name);
        }

        // 启动 stdio 子进程并完成握手（listTools 依赖 initialize 先完成）
        client.initialize().block();
        CLIENTS.put(name, client);

        if (!shutdownHookRegistered) {
            Runtime.getRuntime().addShutdownHook(new Thread(AgentMcp::close));
            shutdownHookRegistered = true;
        }
        return client;
    }

    private static void registerDefaultClient() {
        registerClient(DEFAULT_CLIENT_NAME, resolveServerJar());
    }

    /** 把一个客户端暴露的 MCP 工具转换成 AgentTool。 */
    private static List<AgentTool> toAgentTools(McpClientWrapper client) {
        List<McpSchema.Tool> tools = client.listTools().block();
        List<AgentTool> agentTools = new ArrayList<>();
        if (tools == null || tools.isEmpty()) {
            return agentTools;
        }

        for (McpSchema.Tool tool : tools) {
            boolean readOnly = tool.annotations() != null
                    && Boolean.TRUE.equals(tool.annotations().readOnlyHint());
            McpTool mcpTool = new McpTool(
                    tool.name(),
                    tool.description() == null ? "" : tool.description(),
                    McpTool.convertMcpSchemaToParameters(tool.inputSchema(), Set.of()),
                    tool.outputSchema() == null
                            ? null : new ConcurrentHashMap<>(tool.outputSchema()),
                    client,
                    Map.of(),
                    client.getName(),
                    readOnly);
            agentTools.add(mcpTool);
        }
        return agentTools;
    }

    /** 关闭所有 MCP 连接（一般交给 JVM 关闭钩子即可）。 */
    public static synchronized void close() {
        for (McpClientWrapper client : new ArrayList<>(CLIENTS.values())) {
            try {
                client.close();
            } catch (RuntimeException ignored) {
                // 关闭单个连接失败不影响其它连接
            }
        }
        CLIENTS.clear();
    }

    /** 定位 mcp-server 的 fat jar：系统属性 > 环境变量 > 项目默认路径。 */
    private static String resolveServerJar() {
        String configured = System.getProperty("mcp.server.jar");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("MCP_SERVER_JAR");
        }

        Path jar;
        if (configured != null && !configured.isBlank()) {
            jar = Paths.get(configured);
        } else {
            // 优先按当前工作目录推断（从项目根目录运行时）
            jar = Paths.get("mcp-server", "target", "knowledge-mcp-server.jar")
                    .toAbsolutePath().normalize();
            if (!Files.isRegularFile(jar)) {
                // 兼容 IDE 工作目录不是项目根目录的情况
                try {
                    Path classes = Paths.get(AgentMcp.class.getProtectionDomain()
                            .getCodeSource()
                            .getLocation()
                            .toURI());
                    jar = classes.getParent()
                            .getParent()
                            .resolve("mcp-server")
                            .resolve("target")
                            .resolve("knowledge-mcp-server.jar");
                } catch (URISyntaxException e) {
                    throw new IllegalStateException("无法定位 MCP Server jar", e);
                }
            }
        }

        jar = jar.toAbsolutePath().normalize();
        if (!Files.isRegularFile(jar)) {
            throw new IllegalStateException("找不到 MCP Server jar: " + jar
                    + "，请先在 mcp-server 目录执行 mvn package");
        }
        return jar.toString();
    }
}
