package com.exemplo.agente;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SafeGuardAdvisor;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Flux;

/**
 * Monta o agente (modelo + ferramentas + advisors) e o executa de duas formas:
 * resposta estruturada (JSON) ou texto em streaming.
 */
@Service
public class AgenteService {

    private static final String CONVERSA_PADRAO = "padrao";

    static final String MENSAGEM_BLOQUEIO = "Por segurança, não envie senhas, CPF ou dados de cartão por este canal.";
    static final List<String> TERMOS_SENSIVEIS =
        List.of("senha", "Senha", "CPF", "cpf", "número do cartão", "numero do cartao");

    private final ChatClient chatClient;
    private final CancelamentosPendentes cancelamentosPendentes;
    private final GuardrailSaida guardrailSaida;
    private final MetricasAgente metricas;
    private final String modeloReserva;

    // O Spring Boot já injeta um ChatClient.Builder configurado para o provedor do pom,
    // o ChatMemory gravado no banco e o VectorStore do pgvector
    public AgenteService(ChatClient.Builder builder, ChatModel chatModel, PedidoTools pedidoTools,
                         PoliticaTools politicaTools, CancelamentosPendentes cancelamentosPendentes,
                         GuardrailSaida guardrailSaida, MetricasAgente metricas, Prompts prompts,
                         ChatMemory chatMemory, VectorStore vectorStore,
                         @Value("${agente.rag.modo:ferramenta}") String modoRag,
                         @Value("${agente.rag.modelo-transformacao:gemini-3.1-flash-lite}") String modeloTransformacao,
                         @Value("${agente.modelo.reserva:}") String modeloReserva) {
        this.modeloReserva = modeloReserva;
        this.cancelamentosPendentes = cancelamentosPendentes;
        this.guardrailSaida = guardrailSaida;
        this.metricas = metricas;
        String modo = switch (modoRag.toLowerCase()) {
            case "advisor", "avancado" -> modoRag.toLowerCase();
            default -> "ferramenta";
        };
        boolean ragComoFerramenta = modo.equals("ferramenta");
        System.out.println(">>> RAG no modo: " + modo);

        // O system prompt e as instruções de cada modo de RAG ficam em src/main/resources/prompts/agente
        String instrucoesPoliticas = prompts.texto(ragComoFerramenta
            ? "agente/politicas-ferramenta" : "agente/politicas-contexto").strip();
        builder
            .defaultSystem(prompts.template("agente/sistema")
                .render(Map.of("instrucoes_politicas", instrucoesPoliticas)))
            .defaultAdvisors(
                // Guardrail: bloqueia a mensagem antes de chegar ao modelo (e de ir para a memória)
                SafeGuardAdvisor.builder()
                    .sensitiveWords(TERMOS_SENSIVEIS)
                    .failureResponse(MENSAGEM_BLOQUEIO)
                    .order(Ordered.HIGHEST_PRECEDENCE)
                    .build(),
                // Antes da chamada, injeta o histórico da conversa; depois, grava a nova troca
                MessageChatMemoryAdvisor.builder(chatMemory).build());

        if (ragComoFerramenta) {
            // O modelo busca na política só quando precisa: perguntas sobre pedidos não geram embedding
            builder.defaultTools(pedidoTools, politicaTools);
        }
        else if (modo.equals("avancado")) {
            // RAG modular: a pergunta é comprimida, reescrita e expandida antes da busca (ver RagAvancado)
            builder.defaultTools(pedidoTools)
                .defaultAdvisors(RagAvancado.advisor(chatModel, vectorStore, prompts, modeloTransformacao));
        }
        else {
            builder.defaultTools(pedidoTools)
                // RAG: busca os trechos da política mais parecidos com a pergunta e injeta no prompt, sempre
                .defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore)
                    .searchRequest(SearchRequest.builder()
                        .topK(3)                   // no máximo 3 trechos
                        .similarityThreshold(0.5)  // ignora trechos pouco relacionados
                        .build())
                    // O template padrão manda responder só com o contexto, e o modelo deixa de usar as ferramentas
                    .promptTemplate(prompts.template("rag/question-answer"))
                    .build());
        }

        this.chatClient = builder.defaultAdvisors(new SimpleLoggerAdvisor()).build();
    }

    /** Resposta completa, convertida para o record. Tenta de novo uma vez se o modelo não gerar nada utilizável. */
    public RespostaAgente perguntar(String conversaId, String mensagem, Authentication usuario) {
        // Na resposta estruturada, o texto fixo do SafeGuardAdvisor não é um JSON e quebraria a conversão.
        // Por isso a mesma verificação é feita aqui antes; no streaming, quem bloqueia é o próprio advisor.
        if (TERMOS_SENSIVEIS.stream().anyMatch(mensagem::contains)) {
            metricas.guardrail("entrada");
            return new RespostaAgente(MENSAGEM_BLOQUEIO, List.of(), RespostaAgente.AcaoSugerida.NENHUMA);
        }

        // Um contexto por mensagem do usuário, compartilhado pelas novas tentativas: com um requisicaoId novo
        // a cada tentativa, a repetição conseguiria confirmar um cancelamento solicitado nesta mesma mensagem
        ContextoAgente ctx = contexto(conversaId, usuario);

        RespostaAgente resposta = comReserva(modelo -> tentarEstruturada(ctx, mensagem, modelo));
        if (vazia(resposta)) {
            if (resposta != null) {
                metricas.respostaInvalida();   // o JSON inválido já foi contado em tentarEstruturada
            }
            // O modelo às vezes encerra sem gerar texto ou com JSON inválido; uma nova tentativa costuma funcionar.
            // As ferramentas toleram a repetição: o cancelamento só acontece uma vez.
            resposta = comReserva(modelo -> tentarEstruturada(ctx, mensagem, modelo));
        }
        if (vazia(resposta)) {
            throw new RespostaVaziaException();
        }

        // Guardrail de saída: uma resposta de política sem consultarPolitica é do conhecimento do modelo,
        // não das regras da loja. Tenta mais uma vez pedindo a consulta; se não vier, não arrisca
        if (guardrailSaida.politicaSemConsulta(resposta, ctx)) {
            System.out.println(">>> Guardrail de saída: resposta de política sem consultarPolitica, tentando de novo");
            String comLembrete = mensagem + GuardrailSaida.LEMBRETE_CONSULTAR_POLITICA;
            RespostaAgente novaTentativa = comReserva(modelo -> tentarEstruturada(ctx, comLembrete, modelo));
            resposta = vazia(novaTentativa) || guardrailSaida.politicaSemConsulta(novaTentativa, ctx)
                ? guardrailSaida.politicaNaoConfirmada()
                : novaTentativa;
        }
        resposta = guardrailSaida.conferirPedidos(resposta, mensagem, ctx);
        return comAcaoConferida(resposta, ctx);
    }

    /**
     * O modelo escolhe a ação sugerida e às vezes erra. Para CONFIRMAR_CANCELAMENTO o código sabe a verdade:
     * há ou não um cancelamento aguardando confirmação nesta conversa. As outras ações dependem de
     * interpretar a pergunta e continuam com o modelo.
     */
    private RespostaAgente comAcaoConferida(RespostaAgente resposta, ContextoAgente ctx) {
        boolean aguardandoConfirmacao = cancelamentosPendentes.buscar(ctx).isPresent();
        RespostaAgente.AcaoSugerida acao = resposta.acaoSugerida();

        if (aguardandoConfirmacao) {
            acao = RespostaAgente.AcaoSugerida.CONFIRMAR_CANCELAMENTO;
        }
        else if (acao == RespostaAgente.AcaoSugerida.CONFIRMAR_CANCELAMENTO || acao == null) {
            acao = RespostaAgente.AcaoSugerida.NENHUMA;   // sem pendência, não há o que confirmar
        }

        if (acao != resposta.acaoSugerida()) {
            System.out.printf(">>> acaoSugerida corrigida pelo código: %s -> %s%n", resposta.acaoSugerida(), acao);
        }
        return new RespostaAgente(resposta.resposta(), resposta.pedidosCitados(), acao);
    }

    /**
     * Texto em streaming: os pedaços da resposta chegam ao cliente conforme o modelo gera.
     * Sem guardrail de saída: o texto sai antes de estar completo para ser conferido.
     */
    public Flux<String> perguntarEmStreaming(String conversaId, String mensagem, Authentication usuario) {
        ContextoAgente ctx = contexto(conversaId, usuario);
        AtomicBoolean comecou = new AtomicBoolean(false);
        return requisicao(ctx, mensagem, null).stream().content()
            .doOnNext(pedaco -> comecou.set(true))
            // Só dá para trocar de modelo antes do primeiro pedaço; depois, o cliente já recebeu parte do texto
            .onErrorResume(erro -> !comecou.get() && podeUsarReserva(erro), erro -> {
                avisarTroca(erro);
                return requisicao(ctx, mensagem, modeloReserva).stream().content();
            });
    }

    /** Chama o modelo principal (modelo = null) e, se ele falhar de forma passageira, o reserva. */
    private <T> T comReserva(Function<String, T> chamada) {
        try {
            return chamada.apply(null);
        }
        catch (RuntimeException erro) {
            if (!podeUsarReserva(erro)) {
                throw erro;
            }
            avisarTroca(erro);
            return chamada.apply(modeloReserva);
        }
    }

    private boolean podeUsarReserva(Throwable erro) {
        return !modeloReserva.isBlank() && FalhasDoModelo.passageira(erro);
    }

    private void avisarTroca(Throwable erro) {
        metricas.usoDaReserva();
        System.out.println(">>> Modelo principal indisponível (" + erro.getMessage() + "), usando reserva: " + modeloReserva);
    }

    private RespostaAgente tentarEstruturada(ContextoAgente ctx, String mensagem, String modelo) {
        try {
            return requisicao(ctx, mensagem, modelo).call().entity(RespostaAgente.class);
        }
        catch (RuntimeException e) {
            if (ehFalhaDeConversao(e)) {
                System.out.println(">>> Resposta do modelo não pôde ser convertida para JSON: " + e.getMessage());
                metricas.respostaInvalida();
                return null;
            }
            throw e;
        }
    }

    private static ContextoAgente contexto(String conversaId, Authentication usuario) {
        String conversa = conversaId == null || conversaId.isBlank() ? CONVERSA_PADRAO : conversaId;

        // Tudo que identifica o cliente vem da autenticação, nunca do texto da pergunta
        return new ContextoAgente(
            SecurityConfig.CLIENTE_DO_USUARIO.get(usuario.getName()),
            ContextoAgente.chaveDaConversa(usuario.getName(), conversa),
            UUID.randomUUID().toString());
    }

    private ChatClient.ChatClientRequestSpec requisicao(ContextoAgente ctx, String mensagem, String modelo) {
        ChatClient.ChatClientRequestSpec requisicao = chatClient.prompt();
        if (modelo != null) {
            // Troca só o modelo desta requisição; ferramentas, advisors e system prompt continuam os mesmos
            requisicao = requisicao.options(GoogleGenAiChatOptions.builder().model(modelo));
        }
        return requisicao
            .user(mensagem)
            .toolContext(ctx.comoMapa())
            .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, ctx.chaveConversa()));
    }

    private static boolean vazia(RespostaAgente resposta) {
        return resposta == null || resposta.resposta() == null || resposta.resposta().isBlank();
    }

    private static boolean ehFalhaDeConversao(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String nome = t.getClass().getName();
            if (nome.contains("Json") || nome.contains("jackson")) {
                return true;
            }
        }
        return false;
    }

    public static class RespostaVaziaException extends RuntimeException {
        RespostaVaziaException() {
            super("O modelo não gerou uma resposta.");
        }
    }
}
