package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.exemplo.agente.agente.RespostaAgente.AcaoSugerida;

import com.exemplo.agente.agente.AgenteService;
import com.exemplo.agente.pedido.CancelamentosPendentes;
import com.exemplo.agente.agente.ContextoAgente;

/** CONFIRMAR_CANCELAMENTO vem do estado real da conversa, não da escolha do modelo. */
class AcaoSugeridaTest extends TesteSemModelo {

    @Autowired
    AgenteService agente;

    @Autowired
    CancelamentosPendentes pendentes;

    // Com 64 caracteres, o máximo aceito: a chave da conversa precisa caber na coluna da memória
    private final String conversa = ("acao-" + UUID.randomUUID() + UUID.randomUUID()).substring(0, 64);

    /** O modelo simulado responde com a ação informada. */
    private void modeloSugere(AcaoSugerida acao) {
        when(chatModel.getOptions()).thenReturn(GoogleGenAiChatOptions.builder().model("modelo-teste").build());
        String json = "{\"resposta\":\"Texto do modelo\",\"pedidosCitados\":[3],\"acaoSugerida\":\"" + acao + "\"}";
        when(chatModel.call(any(Prompt.class)))
            .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(json)))));
    }

    private AcaoSugerida acaoDaResposta() {
        return agente.perguntar(conversa, "Mensagem qualquer", new UsernamePasswordAuthenticationToken("ana", null))
            .acaoSugerida();
    }

    @Test
    void comCancelamentoPendenteAAcaoEhConfirmarMesmoQueOModeloDigaOutraCoisa() {
        pendentes.registrar(ContextoAgente.chaveDaConversa("ana", conversa), "requisicao-anterior", 3L);
        modeloSugere(AcaoSugerida.CONTATAR_ATENDIMENTO);

        assertThat(acaoDaResposta()).isEqualTo(AcaoSugerida.CONFIRMAR_CANCELAMENTO);
    }

    @Test
    void semCancelamentoPendenteNaoHaOQueConfirmar() {
        modeloSugere(AcaoSugerida.CONFIRMAR_CANCELAMENTO);

        assertThat(acaoDaResposta()).isEqualTo(AcaoSugerida.NENHUMA);
    }

    @Test
    void contatarAtendimentoContinuaComOModelo() {
        modeloSugere(AcaoSugerida.CONTATAR_ATENDIMENTO);

        assertThat(acaoDaResposta()).isEqualTo(AcaoSugerida.CONTATAR_ATENDIMENTO);
    }

    @Test
    void pendenciaDeOutroUsuarioNaoInfluencia() {
        // Mesmo conversaId, mas do bruno: a chave da conversa inclui o usuário
        pendentes.registrar(ContextoAgente.chaveDaConversa("bruno", conversa), "requisicao-do-bruno", 4L);
        modeloSugere(AcaoSugerida.NENHUMA);

        assertThat(acaoDaResposta()).isEqualTo(AcaoSugerida.NENHUMA);
    }
}
