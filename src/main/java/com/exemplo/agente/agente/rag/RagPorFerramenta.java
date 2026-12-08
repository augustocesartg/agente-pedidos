package com.exemplo.agente.agente.rag;

import java.util.List;

import org.springframework.stereotype.Component;

/** O modelo busca nas políticas só quando precisa: perguntas sobre pedidos não geram embedding. */
@Component
class RagPorFerramenta implements EstrategiaRag {

    private final PoliticaTools politicaTools;

    RagPorFerramenta(PoliticaTools politicaTools) {
        this.politicaTools = politicaTools;
    }

    @Override
    public ModoRag modo() {
        return ModoRag.FERRAMENTA;
    }

    @Override
    public String promptDasPoliticas() {
        return "agente/politicas-ferramenta";
    }

    @Override
    public List<Object> ferramentas() {
        return List.of(politicaTools);
    }
}
