package org.example.constant;

import io.agentscope.core.embedding.EmbeddingModel;
import io.agentscope.core.embedding.ollama.OllamaTextEmbedding;
import io.agentscope.core.model.Model;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.dashscope.EndpointType;
import io.agentscope.extensions.model.ollama.OllamaChatModel;

public class ConstantUtil {

    public static final String FILE_PATH = "E:/ai项目/demo/knowledge/store.json";
    public static final String OLLAMA_BASE_URL = "http://localhost:11434";
    public static final String OLLAMA_LLM_MODEL = "qwen3-vl:4b";

    public static final String EMBEDDING_MODEL = "nomic-embed-text";

    public static final String DASH_LLM_MODEL = "deepseek-v4.1-flash";
    public static final String DASH_LLM_KEY = "sk-ws-H.XLDXDEY.9m2i.MEYCIQDHllYH87EPXtCreyzkCdq_KnX306jS_tmGQAFxZ4AX0wIhAPNmBMndCz-Cq8ohmYoAY5ndVvBkWjOnvxtY17Uo0Gna";

    public static EmbeddingModel embedding() {
        return OllamaTextEmbedding.builder()
                .baseUrl(ConstantUtil.OLLAMA_BASE_URL)
                .modelName(ConstantUtil.EMBEDDING_MODEL)
                .build();
    }

    public static Model llm() {
        DashScopeChatModel dashModel = DashScopeChatModel.builder()
                .endpointType(EndpointType.MULTIMODAL)
                .modelName(ConstantUtil.DASH_LLM_MODEL)
                .apiKey(ConstantUtil.DASH_LLM_KEY)
                .build();

        OllamaChatModel ollamaModel = OllamaChatModel.builder()
                .baseUrl(ConstantUtil.OLLAMA_BASE_URL)
                .modelName(ConstantUtil.OLLAMA_LLM_MODEL)
                .stream(true)
                .build();

        return dashModel;
    }
}
