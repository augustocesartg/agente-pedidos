package com.exemplo.agente.agente.ferramentas;

import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import com.exemplo.agente.agente.ContextoAgente;

/**
 * Decorator: envolve cada ferramenta e, antes de executá-la, registra a chamada no log e no
 * FerramentasChamadas da mensagem. Uma ferramenta nova entra registrada sem escrever nada a mais;
 * antes, cada uma precisava lembrar de se registrar, e a que esquecesse enganava o guardrail.
 */
public final class FerramentaRegistrada implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(FerramentaRegistrada.class);

    private final ToolCallback ferramenta;

    private FerramentaRegistrada(ToolCallback ferramenta) {
        this.ferramenta = ferramenta;
    }

    public static ToolCallback[] envolver(ToolCallback... ferramentas) {
        return Arrays.stream(ferramentas).map(FerramentaRegistrada::new).toArray(ToolCallback[]::new);
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return ferramenta.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return ferramenta.getToolMetadata();
    }

    @Override
    public String call(String entrada) {
        return call(entrada, null);
    }

    @Override
    public String call(String entrada, ToolContext toolContext) {
        String nome = getToolDefinition().name();
        ContextoAgente contexto = ContextoAgente.de(toolContext);
        log.info("Ferramenta chamada pelo modelo: {} {}{}", nome, entrada,
            contexto == null ? "" : " [cliente " + contexto.clienteId() + "]");

        FerramentasChamadas chamadas = FerramentasChamadas.de(toolContext);
        if (chamadas != null) {
            chamadas.registrar(nome);
        }
        return toolContext == null ? ferramenta.call(entrada) : ferramenta.call(entrada, toolContext);
    }
}
