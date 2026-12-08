package com.exemplo.agente.agente.ferramentas;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.chat.model.ToolContext;

/** As ferramentas que o modelo chamou numa mensagem. Preenchido pela FerramentaRegistrada, lido pelos guardrails. */
public final class FerramentasChamadas {

    private static final String CHAVE = "ferramentasChamadas";

    // As ferramentas podem rodar em outras threads: o conjunto precisa aceitar escrita concorrente
    private final Set<String> nomes = ConcurrentHashMap.newKeySet();

    public void registrar(String nome) {
        nomes.add(nome);
    }

    public boolean contem(String nome) {
        return nomes.contains(nome);
    }

    public Map<String, Object> comoMapa() {
        return Map.of(CHAVE, this);
    }

    /** Nulo quando a ferramenta é chamada de fora do agente, como pelo servidor MCP. */
    public static FerramentasChamadas de(ToolContext toolContext) {
        return toolContext == null ? null : (FerramentasChamadas) toolContext.getContext().get(CHAVE);
    }
}
