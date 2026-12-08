package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.exemplo.agente.agente.AgenteService;
import com.exemplo.agente.agente.RespostaAgente;

/** A troca para o modelo reserva, com o modelo simulado falhando do jeito que o SDK do Gemini falha. */
class ModeloReservaTest extends TesteSemModelo {

    private static final String RESPOSTA_JSON =
        "{\"resposta\":\"Resposta do reserva\",\"pedidosCitados\":[],\"acaoSugerida\":\"NENHUMA\"}";

    @Autowired
    AgenteService agente;

    @Value("${agente.modelo.reserva}")
    String reserva;

    @Value("${local.server.port}")
    int porta;

    /** O modelo pedido em cada chamada. */
    private final List<String> modelosChamados = new ArrayList<>();

    @BeforeEach
    void preparar() {
        modelosChamados.clear();
        // O ChatClient parte das opções padrão do ChatModel em cada requisição; o mock precisa tê-las
        when(chatModel.getOptions()).thenReturn(GoogleGenAiChatOptions.builder().model("modelo-principal").build());
    }

    /** O principal falha com o erro informado; o reserva responde. */
    private void principalFalhaCom(RuntimeException erro) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(chamada -> {
            Prompt prompt = chamada.getArgument(0);
            String modelo = prompt.getOptions() == null ? null : prompt.getOptions().getModel();
            modelosChamados.add(modelo);
            if (reserva.equals(modelo)) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage(RESPOSTA_JSON))));
            }
            throw erro;
        });
    }

    // Como o Spring AI entrega o erro do SDK: embrulhado numa RuntimeException
    private static RuntimeException erroDoSdk(RuntimeException causa) {
        return new RuntimeException("Falha ao chamar o Gemini", causa);
    }

    private RespostaAgente perguntar() {
        return agente.perguntar(null, "Quantos pedidos eu tenho?", new UsernamePasswordAuthenticationToken("ana", null));
    }

    @Test
    void cotaEsgotadaNoPrincipalUsaOReserva() {
        principalFalhaCom(erroDoSdk(new ClientException(429, "RESOURCE_EXHAUSTED", "Quota exceeded")));

        assertThat(perguntar().resposta()).isEqualTo("Resposta do reserva");
        assertThat(modelosChamados).containsExactly("modelo-principal", reserva);
    }

    @Test
    void instabilidadeDoProvedorUsaOReserva() {
        principalFalhaCom(erroDoSdk(new ServerException(503, "UNAVAILABLE", "The model is overloaded")));

        assertThat(perguntar().resposta()).isEqualTo("Resposta do reserva");
    }

    @Test
    void erroDefinitivoNaoTentaOReserva() {
        // Chave inválida ou requisição malformada: outro modelo falharia igual, e o erro precisa aparecer
        principalFalhaCom(erroDoSdk(new ClientException(400, "INVALID_ARGUMENT", "API key not valid")));

        assertThatThrownBy(this::perguntar).hasRootCauseInstanceOf(ClientException.class);
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void semNenhumModeloDisponivelARespostaEh503() throws Exception {
        when(chatModel.call(any(Prompt.class)))
            .thenThrow(erroDoSdk(new ClientException(429, "RESOURCE_EXHAUSTED", "Quota exceeded")));

        String ana = "Basic " + Base64.getEncoder().encodeToString("ana:ana123".getBytes());
        HttpResponse<String> resposta = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/agente"))
                .header("Content-Type", "application/json")
                .header("Authorization", ana)
                .POST(HttpRequest.BodyPublishers.ofString("{\"mensagem\":\"Quantos pedidos eu tenho?\"}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());

        assertThat(resposta.statusCode()).isEqualTo(503);
        assertThat(resposta.body()).contains("indisponível");
    }
}
