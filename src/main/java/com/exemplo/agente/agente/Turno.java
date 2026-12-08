package com.exemplo.agente.agente;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.exemplo.agente.agente.ferramentas.FerramentasChamadas;

/**
 * Uma mensagem do usuário e tudo que nasce com ela: o contexto entregue às ferramentas e o registro
 * das ferramentas chamadas. É compartilhado pelas novas tentativas (reserva, resposta vazia, guardrail):
 * com um requisicaoId novo a cada tentativa, a repetição conseguiria confirmar um cancelamento
 * solicitado nesta mesma mensagem.
 */
public final class Turno {

    private final ContextoAgente contexto;
    private final String mensagem;
    private final FerramentasChamadas ferramentas = new FerramentasChamadas();

    public Turno(Long clienteId, String chaveConversa, String mensagem) {
        this.contexto = new ContextoAgente(clienteId, chaveConversa, UUID.randomUUID().toString());
        this.mensagem = mensagem;
    }

    public ContextoAgente contexto() {
        return contexto;
    }

    public String mensagem() {
        return mensagem;
    }

    public FerramentasChamadas ferramentas() {
        return ferramentas;
    }

    /** O que o Spring AI repassa às ferramentas (ToolContext) a cada chamada. */
    Map<String, Object> toolContext() {
        Map<String, Object> mapa = new HashMap<>(contexto.comoMapa());
        mapa.putAll(ferramentas.comoMapa());
        return mapa;
    }
}
