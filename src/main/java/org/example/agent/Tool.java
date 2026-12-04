package org.example.agent;

import cn.hutool.core.bean.BeanUtil;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.ToolCallParam;
import io.agentscope.core.tool.ToolExecutionContext;
import io.agentscope.core.tool.Toolkit;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AgentScope 编程式工具：直接实现 AgentTool 接口，不用 @Tool 注解。
 *
 * <p>工具的元数据（名称/描述/JSON Schema）和执行逻辑都由 Java 代码给出，
 * 适合运行时根据配置或数据库动态构造工具的场景。
 */
public class Tool implements AgentTool {

    @Override
    public String getName() {
        return "query_order";
    }

    @Override
    public String getDescription() {
        return "根据订单号查询订单状态";
    }

    /** 告诉大模型这个工具需要什么参数。 */
    @Override
    public Map<String, Object> getParameters() {
        Map<String, Object> orderId = new LinkedHashMap<>();
        orderId.put("type", "string");
        orderId.put("description", "订单编号，例如 12345");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("orderId", orderId);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("orderId"));
        return schema;
    }

    /** 大模型请求调用时执行这里，返回结果给大模型。 */
    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        Map<String, Object> input = param.getInput() == null ? Map.of() : param.getInput();
        Object raw = input.get("orderId");
        String orderId = raw == null ? "" : raw.toString();

        RuntimeContext runtimeContext = param.getRuntimeContext();
        Map<String, Object> extra = runtimeContext.getExtra();

        ContextModel contextModel = BeanUtil.copyProperties(extra, ContextModel.class);
        System.out.printf("age:"+contextModel.getAge() + "  name:"+contextModel.getName());

        String result = "订单 " + orderId + " 状态：已发货";
        return Mono.just(ToolResultBlock.builder()
                .output(TextBlock.builder().text(result).build())
                .build());
    }



}
