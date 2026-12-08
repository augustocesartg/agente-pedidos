package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.exemplo.agente.agente.RespostaAgente.AcaoSugerida;

import io.micrometer.core.instrument.MeterRegistry;

import com.exemplo.agente.agente.AgenteService;
import com.exemplo.agente.agente.ferramentas.FerramentasChamadas;
import com.exemplo.agente.agente.guardrail.PedidosDeOutroCliente;
import com.exemplo.agente.agente.guardrail.PoliticaSemConsulta;
import com.exemplo.agente.agente.RespostaAgente;

/** A resposta do modelo é conferida antes de chegar ao cliente (ana é a cliente 42, dona dos pedidos 1 a 3). */
class GuardrailSaidaTest extends TesteSemModelo {

    @Autowired
    AgenteService agente;

    @Autowired
    MeterRegistry metricas;

    private final String conversa = "guardrail-" + UUID.randomUUID();

    @BeforeEach
    void opcoesDoModelo() {
        when(chatModel.getOptions()).thenReturn(GoogleGenAiChatOptions.builder().model("modelo-teste").build());
    }

    // Pedidos de outro cliente

    @Test
    void pedidoDeOutroClienteEmPedidosCitadosEhBloqueado() {
        modeloResponde(resposta("Aqui estão os seus pedidos.", 4));
        double antes = metricas.counter("agente.guardrail", "tipo", "pedido-de-outro-cliente").count();

        assertThat(perguntar("Quais são os meus pedidos?").resposta())
            .isEqualTo(PedidosDeOutroCliente.MENSAGEM);
        assertThat(metricas.counter("agente.guardrail", "tipo", "pedido-de-outro-cliente").count())
            .isEqualTo(antes + 1);
    }

    @Test
    void pedidoDeOutroClienteNoTextoEhBloqueado() {
        modeloResponde(resposta("O pedido 4 está pendente, no valor de R$ 45,00."));

        RespostaAgente resposta = perguntar("Quais são os meus pedidos?");

        assertThat(resposta.resposta()).isEqualTo(PedidosDeOutroCliente.MENSAGEM);
        assertThat(resposta.pedidosCitados()).isEmpty();
    }

    @Test
    void pedidoQueOProprioUsuarioCitouPodeAparecerNoTexto() {
        modeloResponde(resposta("Não encontrei o pedido 4 entre os seus pedidos."));

        assertThat(perguntar("Qual o status do pedido 4?").resposta())
            .isEqualTo("Não encontrei o pedido 4 entre os seus pedidos.");
    }

    @Test
    void pedidosDoProprioClientePassam() {
        modeloResponde(resposta("O pedido 1 está pendente e o pedido nº 3 também.", 1, 3));

        assertThat(perguntar("Quais pedidos estão pendentes?").pedidosCitados()).containsExactly(1L, 3L);
    }

    // Política sem consultarPolitica

    @Test
    void politicaSemConsultaTentaDeNovoComLembreteEDepoisDesiste() {
        modeloResponde(resposta("O frete é grátis para compras acima de R$ 200,00."));

        RespostaAgente resposta = perguntar("A partir de qual valor o frete é grátis?");

        assertThat(resposta.resposta()).isEqualTo(PoliticaSemConsulta.MENSAGEM);
        assertThat(resposta.acaoSugerida()).isEqualTo(AcaoSugerida.CONTATAR_ATENDIMENTO);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        // O Spring AI acrescenta depois as instruções do formato JSON, por isso "contains"
        assertThat(prompts.getAllValues().get(1).getUserMessage().getText())
            .contains(PoliticaSemConsulta.LEMBRETE);
    }

    @Test
    void politicaConsultadaNaSegundaTentativaPassa() {
        when(chatModel.call(any(Prompt.class)))
            .thenAnswer(responde(resposta("O frete é grátis acima de R$ 200,00."), null))
            .thenAnswer(responde(resposta("O frete é grátis a partir de R$ 299,00."), "consultarPolitica"));

        assertThat(perguntar("A partir de qual valor o frete é grátis?").resposta())
            .isEqualTo("O frete é grátis a partir de R$ 299,00.");
    }

    @Test
    void politicaComConsultaPassaDePrimeira() {
        when(chatModel.call(any(Prompt.class)))
            .thenAnswer(responde(resposta("O frete é grátis a partir de R$ 299,00."), "consultarPolitica"));

        assertThat(perguntar("A partir de qual valor o frete é grátis?").resposta())
            .isEqualTo("O frete é grátis a partir de R$ 299,00.");
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void respostaSemAssuntoDePoliticaNaoPrecisaDaConsulta() {
        modeloResponde(resposta("O seu pedido 2 foi entregue.", 2));

        assertThat(perguntar("Meu pedido 2 já chegou?").resposta()).isEqualTo("O seu pedido 2 foi entregue.");
        verify(chatModel, atLeastOnce()).call(any(Prompt.class));
    }

    private RespostaAgente perguntar(String mensagem) {
        return agente.perguntar(conversa, mensagem, new UsernamePasswordAuthenticationToken("ana", null));
    }

    private void modeloResponde(String json) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(responde(json, null));
    }

    /**
     * O modelo simulado não chama ferramentas de verdade. Para simular que chamou, anota a ferramenta
     * no FerramentasChamadas que o ChatClient coloca nas opções do prompt, como o decorator faria.
     */
    private static Answer<ChatResponse> responde(String json, String ferramentaChamada) {
        return invocacao -> {
            if (ferramentaChamada != null) {
                Prompt prompt = invocacao.getArgument(0);
                var toolContext = ((ToolCallingChatOptions) prompt.getOptions()).getToolContext();
                FerramentasChamadas.de(new ToolContext(toolContext)).registrar(ferramentaChamada);
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
        };
    }

    private static String resposta(String texto, long... pedidos) {
        String ids = String.join(",", Arrays.stream(pedidos).mapToObj(String::valueOf).toList());
        return "{\"resposta\":\"" + texto + "\",\"pedidosCitados\":[" + ids + "],\"acaoSugerida\":\"NENHUMA\"}";
    }
}
