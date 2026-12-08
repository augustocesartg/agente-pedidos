package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.opentest4j.TestAbortedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;

import tools.jackson.databind.json.JsonMapper;

import com.exemplo.agente.web.AgenteController;

/**
 * O agente rodando só com o modelo reserva. Garante que ele consulta as ferramentas em vez de responder
 * de memória: os modelos "lite" testados respondiam sem chamar nenhuma ferramenta e inventavam prazos
 * e valores. Se um dia a reserva mudar ou o modelo for atualizado, este teste avisa.
 *
 * Usa o Gemini de verdade: rode com "mvn test -Pmodelo" e a variável GEMINI_API_KEY definida.
 */
@Tag("modelo")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.ai.google.genai.chat.options.model=${agente.modelo.reserva}",
    "management.tracing.sampling.probability=0.0"
})
@Import(ContainersDeTeste.class)
@ExtendWith(OutputCaptureExtension.class)
class ModeloReservaComModeloTest {

    // Intervalo entre chamadas para não estourar o limite por minuto do nível gratuito
    private static final Duration PAUSA = Duration.ofSeconds(10);

    /** @param fato trecho que a resposta precisa conter, tirado dos documentos ou dos dados de teste */
    record Caso(String pergunta, String ferramenta, String fato) {
        @Override
        public String toString() {
            return pergunta;
        }
    }

    static Stream<Caso> casos() {
        return Stream.of(
            new Caso("Qual o prazo de entrega para o Sul?", "consultarPolitica", "5 dias"),
            new Caso("A partir de qual valor de compra o frete é grátis?", "consultarPolitica", "299"),
            new Caso("Quanto tempo de garantia do fabricante tem um eletrônico?", "consultarPolitica", "12 meses"),
            new Caso("Qual o valor do meu pedido 1?", "buscarPedidos", "150"));
    }

    @Value("${local.server.port}")
    int porta;

    @Value("${agente.modelo.reserva}")
    String modeloReserva;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    @ParameterizedTest
    @MethodSource("casos")
    void reservaConsultaAFerramentaAntesDeResponder(Caso caso, CapturedOutput saida) throws Exception {
        Thread.sleep(PAUSA);
        int inicio = saida.getOut().length();

        HttpResponse<String> resposta = perguntar(caso.pergunta());
        System.out.println(">>> [" + modeloReserva + "] " + caso.pergunta() + "\n    " + resposta.body());

        if (resposta.statusCode() == 503) {
            throw new TestAbortedException("Modelo reserva " + modeloReserva + " indisponível agora");
        }
        assertThat(resposta.statusCode()).isEqualTo(200);

        String logDaPergunta = saida.getOut().substring(inicio);
        assertThat(logDaPergunta)
            .as("o modelo %s deveria chamar %s em vez de responder de memória", modeloReserva, caso.ferramenta())
            .contains("Ferramenta chamada pelo modelo: " + caso.ferramenta());
        assertThat(json.readTree(resposta.body()).get("resposta").asString()).containsIgnoringCase(caso.fato());
    }

    private HttpResponse<String> perguntar(String mensagem) throws Exception {
        String corpo = json.writeValueAsString(new AgenteController.Pergunta(
            "reserva-" + UUID.randomUUID().toString().substring(0, 8), mensagem));

        return http.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/agente"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("ana:ana123".getBytes()))
                .timeout(Duration.ofMinutes(3))
                .POST(HttpRequest.BodyPublishers.ofString(corpo))
                .build(),
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
