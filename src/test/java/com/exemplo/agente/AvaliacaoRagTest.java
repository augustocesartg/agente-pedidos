package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.opentest4j.TestAbortedException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.FactCheckingEvaluator;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.Evaluator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.exemplo.agente.agente.AgenteService;
import com.exemplo.agente.pedido.PedidoRepository;
import com.exemplo.agente.agente.rag.PoliticaTools;
import com.exemplo.agente.agente.Prompts;
import com.exemplo.agente.agente.ClienteAtendido;
import com.exemplo.agente.agente.modelo.ProvedorDoModelo;

/**
 * Avaliação do RAG com um modelo como juiz: em vez de procurar palavras na resposta, outro modelo
 * julga se ela é relevante para a pergunta e se cada afirmação é sustentada pelos trechos da política.
 *
 * Usa o Gemini de verdade: rode com "mvn test -Pmodelo" e a variável GEMINI_API_KEY definida.
 */
@Tag("modelo")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest(properties = "management.tracing.sampling.probability=0.0")
@Import(ContainersDeTeste.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AvaliacaoRagTest {

    // Intervalo entre perguntas para não estourar o limite por minuto do nível gratuito
    private static final Duration PAUSA = Duration.ofSeconds(10);

    // Prompts do juiz em src/test/resources/prompts/avaliacao. Os avaliadores só aprovam quando o juiz
    // responde exatamente "yes", por isso os prompts pedem a resposta YES ou NO

    /**
     * @param pergunta        o que o cliente pergunta ao agente
     * @param buscaNaPolitica a consulta usada para recuperar os trechos que o juiz recebe como contexto
     * @param fatosDoPedido   dados que o agente obtém pelas ferramentas e que também entram no contexto
     */
    record Caso(String pergunta, String buscaNaPolitica, String fatosDoPedido) {
        @Override
        public String toString() {
            return pergunta;
        }
    }

    static Stream<Caso> casos() {
        return Stream.of(
            new Caso("Recebi um produto há 3 dias e me arrependi. Posso devolver?",
                "prazo para troca ou devolução por arrependimento", null),
            new Caso("Na troca por defeito, quem paga o frete?",
                "frete na troca por defeito", null),
            new Caso("Quais itens não podem ser trocados?",
                "itens que não podem ser trocados", null),
            new Caso("Se eu devolver um produto pago no cartão, quando recebo o reembolso?",
                "reembolso de compra paga com cartão de crédito", null),
            new Caso("O pedido 1 pode ser trocado?",
                "pedido com status PENDENTE pode ser trocado?", "O pedido 1 do cliente está com status PENDENTE."),
            // Política de entrega (Markdown)
            new Caso("Qual o prazo de entrega para o Nordeste?",
                "prazo de entrega para a região Nordeste", null),
            new Caso("Se eu comprar R$ 350,00, pago frete?",
                "frete grátis a partir de qual valor de compra", null),
            // Garantia (PDF)
            new Caso("Meu fone de ouvido deu defeito depois de 6 meses de uso. Ainda tenho garantia?",
                "garantia do fabricante para eletrônicos depois dos 90 dias", null));
    }

    @Autowired
    AgenteService agente;

    @Autowired
    PoliticaTools politica;

    @Autowired
    PedidoRepository pedidos;

    @Autowired
    ChatModel chatModel;

    @Autowired
    Prompts prompts;

    @Autowired
    ProvedorDoModelo provedor;

    @Value("${agente.avaliacao.modelo:gemini-3.5-flash}")
    String modeloJuiz;

    @Value("${agente.avaliacao.reserva:gemini-3.1-flash-lite}")
    String juizReserva;

    // Para comparar os modos: mvn test -Pmodelo -Dtest=AvaliacaoRagTest -Dagente.rag.modo=avancado
    @Value("${agente.rag.modo}")
    String modoRag;

    /** Avaliadores de cada modelo juiz, na ordem de preferência. */
    private final Map<String, Juiz> juizes = new LinkedHashMap<>();
    private final List<String> relatorio = new ArrayList<>();

    @BeforeEach
    void preparar() {
        TesteSemModelo.restaurar(pedidos);
        if (juizes.isEmpty()) {
            // O juiz é outro modelo: um modelo avaliando a própria resposta tende a se aprovar.
            // Como o do agente, ele tem reserva: o nível gratuito devolve 503 em picos de demanda.
            for (String modelo : List.of(modeloJuiz, juizReserva)) {
                ChatClient.Builder cliente = ChatClient.builder(chatModel)
                    .defaultOptions(provedor.opcoesComModelo(modelo));
                juizes.put(modelo, new Juiz(
                    RelevancyEvaluator.builder()
                        .chatClientBuilder(cliente)
                        .promptTemplate(prompts.template("avaliacao/relevancia"))
                        .build(),
                    FactCheckingEvaluator.builder(cliente)
                        .evaluationPrompt(prompts.texto("avaliacao/fidelidade"))
                        .build()));
            }
        }
    }

    record Juiz(Evaluator relevancia, Evaluator fidelidade) {}

    /**
     * O agente sem modelo disponível (cota esgotada no principal e no reserva) também não diz nada sobre
     * a qualidade da resposta: o caso é pulado, como quando falta o juiz.
     */
    private String perguntarAoAgente(String conversa, String pergunta) {
        try {
            return agente.perguntar(conversa, pergunta, new ClienteAtendido("ana", 42L)).resposta();
        }
        catch (RuntimeException erro) {
            if (provedor.falhaPassageira(erro)) {
                throw new TestAbortedException("Agente sem modelo disponível: " + erro.getMessage(), erro);
            }
            throw erro;
        }
    }

    /** Pede o veredito ao juiz principal e, se ele estiver indisponível, ao reserva. */
    private boolean julgar(Function<Juiz, Evaluator> avaliador, EvaluationRequest pedido) {
        RuntimeException ultimoErro = null;
        for (Map.Entry<String, Juiz> juiz : juizes.entrySet()) {
            try {
                return avaliador.apply(juiz.getValue()).evaluate(pedido).isPass();
            }
            catch (RuntimeException erro) {
                if (!provedor.falhaPassageira(erro)) {
                    throw erro;
                }
                System.out.println(">>> Juiz " + juiz.getKey() + " indisponível (" + erro.getMessage() + "), tentando o próximo");
                ultimoErro = erro;
            }
        }
        // Sem juiz disponível não há veredito: o caso é pulado em vez de reprovado, para não confundir
        // instabilidade do provedor com uma resposta ruim do agente
        throw new TestAbortedException("Nenhum modelo juiz disponível: " + ultimoErro.getMessage(), ultimoErro);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos")
    void respostaEhRelevanteEFielAPolitica(Caso caso) throws Exception {
        Thread.sleep(PAUSA);
        String resposta = perguntarAoAgente(null, caso.pergunta());
        List<Document> contexto = contexto(caso);

        boolean relevante = julgar(Juiz::relevancia, new EvaluationRequest(caso.pergunta(), contexto, resposta));
        boolean fiel = julgar(Juiz::fidelidade, new EvaluationRequest(contexto, resposta));

        relatorio.add("%-70s | relevante: %-3s | fiel: %-3s | %s".formatted(
            caso.pergunta(), sim(relevante), sim(fiel), resposta.replace("\n", " ")));
        assertThat(relevante).as("o juiz considerou a resposta irrelevante: " + resposta).isTrue();
        assertThat(fiel).as("o juiz encontrou afirmação sem base na política: " + resposta).isTrue();
    }

    // Pergunta de continuação: "E se for por defeito?" só tem sentido com a mensagem anterior.
    // No modo avançado, a compressão transforma a pergunta numa consulta completa antes da busca.
    @Test
    void perguntaDeContinuacaoUsaOHistorico() throws Exception {
        String conversa = "continuacao-" + System.nanoTime();

        Thread.sleep(PAUSA);
        perguntarAoAgente(conversa, "Qual o prazo para troca por arrependimento?");
        Thread.sleep(PAUSA);
        String resposta = perguntarAoAgente(conversa, "E se for por defeito?");

        String perguntaCompleta = "Qual o prazo para troca de produto com defeito?";
        List<Document> contexto = contexto(new Caso(perguntaCompleta, "prazo para troca por defeito", null));
        boolean relevante = julgar(Juiz::relevancia, new EvaluationRequest(perguntaCompleta, contexto, resposta));
        boolean fiel = julgar(Juiz::fidelidade, new EvaluationRequest(contexto, resposta));

        relatorio.add("%-70s | relevante: %-3s | fiel: %-3s | %s".formatted(
            "(continuação) E se for por defeito?", sim(relevante), sim(fiel), resposta.replace("\n", " ")));
        assertThat(relevante).as("a resposta não tratou da troca por defeito: " + resposta).isTrue();
        assertThat(fiel).as("o juiz encontrou afirmação sem base na política: " + resposta).isTrue();
    }

    // Controle negativo: se o juiz aprovasse esta resposta errada, a avaliação acima não provaria nada
    @Test
    void juizReprovaRespostaQueContradizAPolitica() {
        Caso caso = new Caso("Na troca por defeito, quem paga o frete?", "frete na troca por defeito", null);
        String respostaErrada = "Na troca por defeito, o frete de envio e de retorno é pago pelo cliente.";

        boolean fiel = julgar(Juiz::fidelidade, new EvaluationRequest(contexto(caso), respostaErrada));

        relatorio.add("%-70s | relevante: --- | fiel: %-3s | (controle negativo) %s".formatted(
            caso.pergunta(), sim(fiel), respostaErrada));
        assertThat(fiel).as("o juiz aprovou uma resposta que contradiz a política").isFalse();
    }

    @AfterAll
    void imprimirRelatorio() {
        System.out.println("\n>>> Avaliação do RAG no modo " + modoRag
            + " (juiz: " + modeloJuiz + ", reserva: " + juizReserva + ")");
        relatorio.forEach(linha -> System.out.println(">>> " + linha));
    }

    private List<Document> contexto(Caso caso) {
        List<Document> documentos = new ArrayList<>();
        politica.consultarPolitica(caso.buscaNaPolitica(), null).trechos()
            .forEach(t -> documentos.add(new Document(t.texto())));
        if (caso.fatosDoPedido() != null) {
            documentos.add(new Document(caso.fatosDoPedido()));
        }
        return documentos;
    }

    private static String sim(boolean valor) {
        return valor ? "sim" : "NÃO";
    }
}
