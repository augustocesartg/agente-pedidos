package com.exemplo.agente.agente;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.exemplo.agente.agente.ferramentas.EntregaTools;
import com.exemplo.agente.agente.ferramentas.FerramentaRegistrada;
import com.exemplo.agente.agente.ferramentas.PedidoTools;
import com.exemplo.agente.agente.guardrail.GuardrailEntrada;
import com.exemplo.agente.agente.rag.EstrategiaRag;

/**
 * Monta o agente: modelo + system prompt + ferramentas + advisors. O Spring Boot já injeta um
 * ChatClient.Builder configurado para o provedor do pom e o ChatMemory gravado no banco.
 */
@Configuration
@EnableConfigurationProperties(AgenteProperties.class)
class AgenteConfig {

    private static final Logger log = LoggerFactory.getLogger(AgenteConfig.class);

    @Bean
    ChatClient chatClientDoAgente(ChatClient.Builder builder, AgenteProperties propriedades,
                                  List<EstrategiaRag> estrategias, Prompts prompts, PedidoTools pedidoTools, EntregaTools entregaTools,
                                  GuardrailEntrada guardrailEntrada, ChatMemory chatMemory) {
        EstrategiaRag rag = estrategias.stream()
            .filter(e -> e.modo() == propriedades.rag().modo())
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("Sem estratégia para o modo " + propriedades.rag().modo()));
        log.info("RAG no modo: {}", rag.modo());

        // O system prompt e as instruções de cada modo de RAG ficam em src/main/resources/prompts/agente
        String sistema = prompts.template("agente/sistema")
            .render(Map.of("instrucoes_politicas", prompts.texto(rag.promptDasPoliticas()).strip()));

        List<Object> ferramentas = new ArrayList<>(List.of(pedidoTools, entregaTools));
        ferramentas.addAll(rag.ferramentas());

        List<Advisor> advisors = new ArrayList<>(List.of(
            // Guardrail: bloqueia a mensagem antes de chegar ao modelo (e de ir para a memória)
            guardrailEntrada.advisor(),
            // Antes da chamada, injeta o histórico da conversa; depois, grava a nova troca
            MessageChatMemoryAdvisor.builder(chatMemory).build()));
        advisors.addAll(rag.advisors());
        // Mostra no log cada ida e volta com o modelo, para você ver o laço do agente
        advisors.add(new SimpleLoggerAdvisor());

        return builder
            .defaultSystem(sistema)
            .defaultToolCallbacks(FerramentaRegistrada.envolver(ToolCallbacks.from(ferramentas.toArray())))
            .defaultAdvisors(advisors)
            .build();
    }
}
