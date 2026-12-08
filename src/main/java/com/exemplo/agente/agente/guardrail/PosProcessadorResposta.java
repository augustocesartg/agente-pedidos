package com.exemplo.agente.agente.guardrail;

import com.exemplo.agente.agente.RespostaAgente;
import com.exemplo.agente.agente.Turno;

/**
 * Uma regra aplicada à resposta do modelo antes de ela chegar ao cliente. O AgenteService passa a
 * resposta por todas, na ordem de @Order (Chain of Responsibility): cada uma devolve a resposta como
 * está ou uma corrigida. Uma regra nova é só mais um bean.
 */
public interface PosProcessadorResposta {

    RespostaAgente processar(RespostaAgente resposta, Turno turno);
}
