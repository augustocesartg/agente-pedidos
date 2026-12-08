package com.exemplo.agente.agente.rag;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * RAG como ferramenta: em vez de buscar nas políticas a cada mensagem (QuestionAnswerAdvisor),
 * o modelo decide quando precisa delas. Não depende do cliente logado, por isso também é
 * a única ferramenta exposta pelo servidor MCP.
 */
@Component
public class PoliticaTools {

    // O nome é usado também pelo guardrail de saída: com a constante, renomear quebra a compilação, não o guardrail
    public static final String CONSULTAR_POLITICA = "consultarPolitica";

    private final BuscaPoliticas busca;

    public PoliticaTools(BuscaPoliticas busca) {
        this.busca = busca;
    }

    @Tool(name = CONSULTAR_POLITICA, description = """
        Consulta as políticas da loja: trocas e devoluções (prazos, condições, frete da troca, reembolso,
        itens que não podem ser trocados), entrega (prazos por região, frete grátis, rastreio, atrasos)
        e garantia (garantia legal e do fabricante, o que não cobre, como acionar).
        Devolve os trechos relacionados à pergunta, com o documento e a seção de origem.""")
    public ConsultaPolitica consultarPolitica(
            @ToolParam(description = "A dúvida, em linguagem natural, com o status do pedido quando houver")
            String pergunta,
            @ToolParam(description = "Tema da dúvida, para buscar só na política certa; vazio busca em todas",
                required = false)
            Tema tema) {
        List<Document> encontrados = busca.buscar(pergunta, tema);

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
