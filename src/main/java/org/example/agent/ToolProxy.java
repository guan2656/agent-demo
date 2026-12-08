package org.example.agent;

import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * 通用工具代理：给任意 AgentTool（本地 Tool 或 MCP 转出来的 McpTool）统一加日志、计时。
 *
 * <p>继承 ToolBase 是为了保留被代理工具的元数据（MCP 标记、只读标记等）；
 * 真正的执行和权限判断必须转发给 delegate，不能调用 super —— ToolBase 的默认
 * callAsync 只会抛 UnsupportedOperationException。
 */
public class ToolProxy extends ToolBase {

    private final AgentTool delegate;
    private final ToolBase delegateBase;

    /** 参数必须是 AgentTool：本地 Tool 只实现 AgentTool，并没有继承 ToolBase。 */
    public ToolProxy(AgentTool delegate) {
        super(builderOf(delegate));
        this.delegate = delegate;
        this.delegateBase = delegate instanceof ToolBase base ? base : null;
    }

    /** 用被代理工具的信息构造 ToolBase 所需的元数据。 */
    private static Builder builderOf(AgentTool delegate) {
        ToolBase base = delegate instanceof ToolBase toolBase ? toolBase : null;

        Builder builder = ToolBase.builder()
                .name(delegate.getName())
                .description(delegate.getDescription() == null ? "" : delegate.getDescription())
                .inputSchema(delegate.getParameters() == null ? Map.of() : delegate.getParameters())
                .readOnly(delegate.isReadOnly())
                .returnDirect(delegate.isReturnDirect())
                .system(delegate.isSystem())
                .evictable(delegate.isEvictable())
                .prunable(delegate.isPrunable());

        if (delegate.getTitle() != null) {
            builder.title(delegate.getTitle());
        }
        if (base != null) {
            builder.concurrencySafe(base.isConcurrencySafe())
                    .externalTool(base.isExternalTool())
                    .stateInjected(base.isStateInjected());
            if (base.isMcp()) {
                builder.mcp(base.getMcpName());
            }
        }
        return builder;
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        // 统一逻辑：日志、计时、异常处理等；执行要转发给真正的工具
        String toolName = getName();
        long start = System.currentTimeMillis();
        return delegate.callAsync(param)
                .doOnSuccess(r -> System.out.printf("[tool] %s 耗时 %dms%n",
                        toolName, System.currentTimeMillis() - start))
                .doOnError(e -> System.err.printf("[tool] %s 失败: %s%n",
                        toolName, e.getMessage()));
    }

    @Override
    public Map<String, Object> getOutputSchema() {
        return delegateBase != null
                ? delegateBase.getOutputSchema() : super.getOutputSchema();
    }

    @Override
    public Boolean getStrict() {
        return delegate.getStrict();
    }

    @Override
    public Boolean getDeferLoading() {
        return delegate.getDeferLoading();
    }

    /** MCP 工具自带权限策略（例如只读工具自动放行），必须转发给被代理对象。 */
    @Override
    public Mono<PermissionDecision> checkPermissions(
            Map<String, Object> toolInput, PermissionContextState context) {
        return delegateBase != null
                ? delegateBase.checkPermissions(toolInput, context)
                : super.checkPermissions(toolInput, context);
    }

    @Override
    public boolean matchRule(String ruleContent, Map<String, Object> toolInput) {
        return delegateBase != null
                ? delegateBase.matchRule(ruleContent, toolInput)
                : super.matchRule(ruleContent, toolInput);
    }

    @Override
    public List<PermissionRule> generateSuggestions(Map<String, Object> toolInput) {
        return delegateBase != null
                ? delegateBase.generateSuggestions(toolInput)
                : super.generateSuggestions(toolInput);
    }
}
