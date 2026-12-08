package com.exemplo.agente.agente.guardrail;

import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.AgenteProperties;
import com.exemplo.agente.agente.ChamadaAoModelo;
import com.exemplo.agente.agente.RespostaAgente;
import com.exemplo.agente.agente.RespostaAgente.AcaoSugerida;
import com.exemplo.agente.agente.RespostaVaziaException;
import com.exemplo.agente.agente.Turno;
import com.exemplo.agente.agente.rag.PoliticaTools;
import com.exemplo.agente.observabilidade.MetricasAgente;

/**
 * Uma resposta sobre política sem a consultarPolitica vem do conhecimento do modelo, não das regras
 * da loja: pode ter prazos e valores inventados. Tenta mais uma vez pedindo a consulta; se não vier,
 * não arrisca. Só vale no modo ferramenta: nos outros, os trechos sempre vão no prompt.
 */
@Component
@Order(1)
public class PoliticaSemConsulta implements PosProcessadorResposta {

    private static final Logger log = LoggerFactory.getLogger(PoliticaSemConsulta.class);

    public static final String MENSAGEM =
        "Não consegui confirmar essa informação nas políticas da loja. Por favor, fale com o atendimento.";
    public static final String LEMBRETE =
        "\n\n(Antes de responder, consulte as políticas da loja com a ferramenta consultarPolitica.)";

    // Assuntos que só as políticas respondem. "Entrega" e "prazo" ficam de fora: aparecem também
    // em respostas sobre o status de um pedido, que vêm da buscarPedidos
    private static final Pattern ASSUNTO_DE_POLITICA = Pattern.compile(
        "(?iu)dias úteis|dias corridos|frete|garantia|reembolso|estorno|troca|devolu|arrependimento");

    private final ChamadaAoModelo chamada;
    private final MetricasAgente metricas;
    private final boolean politicaViaFerramenta;

    public PoliticaSemConsulta(ChamadaAoModelo chamada, MetricasAgente metricas, AgenteProperties propriedades) {
        this.chamada = chamada;
        this.metricas = metricas;
        this.politicaViaFerramenta = propriedades.rag().modo().politicaViaFerramenta();
    }

    @Override
    public RespostaAgente processar(RespostaAgente resposta, Turno turno) {
        if (!semConsulta(resposta, turno)) {
            return resposta;
        }
        log.warn("Guardrail de saída: resposta de política sem consultarPolitica, tentando de novo");
        try {
            RespostaAgente novaTentativa = chamada.responder(turno, turno.mensagem() + LEMBRETE);
            if (!semConsulta(novaTentativa, turno)) {
                return novaTentativa;
            }
        }
        catch (RespostaVaziaException e) {
            // Sem resposta utilizável na nova tentativa: segue para a mensagem padrão
        }
        log.warn("Guardrail de saída: resposta de política sem consultarPolitica, trocada pela mensagem padrão");
        metricas.guardrail("politica-sem-consulta");
        return new RespostaAgente(MENSAGEM, List.of(), AcaoSugerida.CONTATAR_ATENDIMENTO);
    }

    private boolean semConsulta(RespostaAgente resposta, Turno turno) {
        return politicaViaFerramenta
            && !turno.ferramentas().contem(PoliticaTools.CONSULTAR_POLITICA)
            && ASSUNTO_DE_POLITICA.matcher(resposta.resposta()).find();
    }
}
