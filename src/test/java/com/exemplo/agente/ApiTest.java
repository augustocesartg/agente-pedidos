package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;

import com.exemplo.agente.agente.guardrail.GuardrailEntrada;

/** A API vista de fora, por HTTP: segurança, validação, guardrail e o servidor MCP. */
class ApiTest extends TesteSemModelo {

    private static final String ANA = "Basic " + Base64.getEncoder().encodeToString("ana:ana123".getBytes());

    @Value("${local.server.port}")
    int porta;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> post(String caminho, String autorizacao, String corpo, String... cabecalhos)
            throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(corpo));
        if (autorizacao != null) {
            req.header("Authorization", autorizacao);
        }
        if (cabecalhos.length > 0) {
            req.headers(cabecalhos);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    // Na subida, o ChatClient lê as opções padrão do ChatModel; o que importa é não haver chamada ao modelo
    private void modeloNaoFoiChamado() {
        verify(chatModel, never()).call(any(Prompt.class));
        verify(chatModel, never()).stream(any(Prompt.class));
    }

    @Test
    void semCredenciaisRecebe401() throws Exception {
        assertThat(post("/agente", null, "{\"mensagem\":\"Oi\"}").statusCode()).isEqualTo(401);
    }

    @Test
    void mensagemVaziaRecebe400ComOCampo() throws Exception {
        var resposta = post("/agente", ANA, "{\"mensagem\":\"\"}");

        assertThat(resposta.statusCode()).isEqualTo(400);
        assertThat(resposta.body()).contains("mensagem");
        modeloNaoFoiChamado();
    }

    @Test
    void conversaIdComCaracteresInvalidosRecebe400() throws Exception {
        var resposta = post("/agente", ANA, "{\"conversaId\":\"../outra\",\"mensagem\":\"Oi\"}");

        assertThat(resposta.statusCode()).isEqualTo(400);
        assertThat(resposta.body()).contains("conversaId");
    }

    @Test
    void dadoSensivelEhBloqueadoSemChamarOModelo() throws Exception {
        var resposta = post("/agente", ANA, "{\"mensagem\":\"Meu CPF é 123.456.789-00\"}");

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body()).contains(GuardrailEntrada.MENSAGEM_BLOQUEIO);
        modeloNaoFoiChamado();
    }

    @Test
    void servidorMcpExpoeSoAConsultaAPolitica() throws Exception {
        String[] mcp = {"Accept", "application/json, text/event-stream"};

        var inicio = post("/mcp", ANA, """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",
             "capabilities":{},"clientInfo":{"name":"teste","version":"1"}}}""", mcp);
        assertThat(inicio.statusCode()).isEqualTo(200);
        assertThat(inicio.body()).contains("Consulta as políticas da loja");
        String sessao = inicio.headers().firstValue("Mcp-Session-Id").orElseThrow();

        post("/mcp", ANA, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
            "Accept", mcp[1], "Mcp-Session-Id", sessao);
        var ferramentas = post("/mcp", ANA, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}",
            "Accept", mcp[1], "Mcp-Session-Id", sessao);

        assertThat(ferramentas.body()).contains("consultarPolitica")
            .doesNotContain("buscarPedidos", "solicitarCancelamento", "confirmarCancelamento");
    }

    @Test
    void mcpTambemExigeCredenciais() throws Exception {
        assertThat(post("/mcp", null, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}").statusCode())
            .isEqualTo(401);
    }
}
