package com.exemplo.transportadora;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpConfig {

    // O servidor MCP publica as ferramentas dos beans ToolCallbackProvider
    @Bean
    ToolCallbackProvider ferramentasDaTransportadora(RastreioTools rastreio) {
        return MethodToolCallbackProvider.builder().toolObjects(rastreio).build();
    }
}
