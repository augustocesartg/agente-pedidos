package com.exemplo.agente;

import java.util.List;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Component;

/**
 * RAG como ferramenta: em vez de buscar nas políticas a cada mensagem (QuestionAnswerAdvisor),
 * o modelo decide quando precisa delas. Não depende do cliente logado, por isso também é
 * a única ferramenta exposta pelo servidor MCP.
 */
@Component
public class PoliticaTools {

    /** O tema vira filtro nos metadados dos trechos (ver IngestaoDocumentos). */
    public enum Tema { TROCAS, ENTREGA, GARANTIA }

    private final VectorStore vectorStore;

    public PoliticaTools(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @Tool(description = """
        Consulta as políticas da loja: trocas e devoluções (prazos, condições, frete da troca, reembolso,
        itens que não podem ser trocados), entrega (prazos por região, frete grátis, rastreio, atrasos)
        e garantia (garantia legal e do fabricante, o que não cobre, como acionar).
        Devolve os trechos relacionados à pergunta, com o documento e a seção de origem.""")
    public ConsultaPolitica consultarPolitica(
            @ToolParam(description = "A dúvida, em linguagem natural, com o status do pedido quando houver")
            String pergunta,
            @ToolParam(description = "Tema da dúvida, para buscar só na política certa; vazio busca em todas",
                required = false)
            Tema tema,
            ToolContext toolContext) {
        ContextoAgente ctx = ContextoAgente.de(toolContext);
        if (ctx != null) {
            ctx.registrarFerramenta("consultarPolitica");
        }
        System.out.printf(">>> Ferramenta chamada pelo modelo: consultarPolitica(\"%s\", tema=%s)%n", pergunta, tema);

        FilterExpressionBuilder filtro = new FilterExpressionBuilder();
        Filter.Expression expressao = tema == null
            ? filtro.eq("colecao", IngestaoDocumentos.COLECAO).build()
            : filtro.and(filtro.eq("colecao", IngestaoDocumentos.COLECAO), filtro.eq("tema", tema.name())).build();

        List<Document> encontrados = vectorStore.similaritySearch(SearchRequest.builder()
            .query(pergunta)
            .topK(3)
            .similarityThreshold(0.5)
            .filterExpression(expressao)
            .build());

        if (encontrados.isEmpty()) {
            return new ConsultaPolitica(
                "As políticas da loja não tratam desse ponto. Diga ao usuário que as políticas não cobrem essa dúvida.",
                List.of());
        }
        return new ConsultaPolitica("""
            Responda só com base nestes trechos das políticas da loja, sem inventar regras;
            se nenhum trecho responder exatamente à pergunta, diga que as políticas não tratam desse ponto.""",
            encontrados.stream()
                .map(d -> new Trecho(
                    String.valueOf(d.getMetadata().get("fonte")),
                    String.valueOf(d.getMetadata().get("secao")),
                    d.getText()))
                .toList());
    }

    /**
     * Um objeto, e não uma String: o Gemini espera um JSON como resultado de ferramenta, e com texto puro
     * ele chegou a devolver os próprios trechos como resposta final.
     */
    public record ConsultaPolitica(String orientacao, List<Trecho> trechos) {}

    /** Um trecho e a sua origem, para a resposta poder dizer de onde veio a regra. */
    public record Trecho(String fonte, String secao, String texto) {}
}
