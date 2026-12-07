package org.example.agent;

import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;

import java.util.Map;

public class ToolProxy implements AgentTool {
    private final AgentTool delegate;

    public ToolProxy(AgentTool delegate) {
        this.delegate = delegate;
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public String getDescription() {
        return delegate.getDescription();
    }

    @Override
    public Map<String, Object> getParameters() {
        return delegate.getParameters();
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        // 统一逻辑：日志、计时、异常处理等
        String toolName = getName();
        long start = System.currentTimeMillis();
        return delegate.callAsync(param)
                .doOnSuccess(r -> System.out.printf("[tool] %s 耗时 %dms%n",
                        toolName, System.currentTimeMillis() - start))
                .doOnError(e -> System.err.printf("[tool] %s 失败: %s%n",
                        toolName, e.getMessage()));
    }
}
