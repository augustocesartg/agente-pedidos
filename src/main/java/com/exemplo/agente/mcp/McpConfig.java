package com.exemplo.agente.mcp;

import jakarta.servlet.Filter;

import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.exemplo.agente.agente.ferramentas.FerramentaRegistrada;
import com.exemplo.agente.agente.rag.PoliticaTools;

/**
 * O servidor MCP publica as ferramentas dos beans ToolCallbackProvider.
 * Só a política entra: as ferramentas de pedido dependem do cliente logado (ToolContext),
 * que um cliente MCP externo não tem como fornecer.
 */
@Configuration
public class McpConfig {

    @Bean
    ToolCallbackProvider ferramentasMcp(PoliticaTools politicaTools) {
        // Envolvida como no agente, para a chamada aparecer no mesmo log
        return ToolCallbackProvider.from(FerramentaRegistrada.envolver(ToolCallbacks.from(politicaTools)));
    }

    // A biblioteca do MCP responde "text/event-stream" sem charset; clientes como o da IDE
    // leem o UTF-8 como Latin-1. Com o encoding definido antes, o Tomcat acrescenta o charset.
    @Bean
    FilterRegistrationBean<Filter> charsetDoMcp() {
        FilterRegistrationBean<Filter> registro = new FilterRegistrationBean<>((requisicao, resposta, cadeia) -> {
            resposta.setCharacterEncoding("UTF-8");
            cadeia.doFilter(requisicao, resposta);
        });
        registro.addUrlPatterns("/mcp");
        return registro;
    }
}
