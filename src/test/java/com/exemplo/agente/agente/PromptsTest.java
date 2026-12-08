package com.exemplo.agente.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;


/**
 * Os prompts ficam em arquivos e um erro de digitação neles não quebra a compilação.
 * Aqui cada arquivo é carregado e conferido contra as variáveis que o Spring AI preenche.
 */
class PromptsTest {

    private final Prompts prompts = new Prompts(new DefaultResourceLoader());

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
        agente/sistema          | instrucoes_politicas
        rag/question-answer     | query, question_answer_context
        rag/compressao          | history, query
        rag/reescrita           | target, query
        rag/expansao            | number, query
        rag/aumento             | query, context
        avaliacao/relevancia    | query, response, context
        avaliacao/fidelidade    | document, claim
        """)
    void promptTemAsVariaveisQueOSpringAiPreenche(String nome, String variaveis) {
        String texto = prompts.texto(nome);

        for (String variavel : variaveis.split(",\\s*")) {
            assertThat(texto).as("variável {%s} em %s", variavel, nome).contains("{" + variavel + "}");
        }
    }

    @Test
    void instrucoesDeCadaModoNaoTemVariaveis() {
        assertThat(prompts.texto("agente/politicas-ferramenta")).doesNotContain("{").contains("consultarPolitica");
        assertThat(prompts.texto("agente/politicas-contexto")).doesNotContain("{");
    }

    @Test
    void systemPromptMontadoNaoSobraVariavel() {
        String sistema = prompts.template("agente/sistema")
            .render(Map.of("instrucoes_politicas", prompts.texto("agente/politicas-ferramenta").strip()));

        assertThat(sistema)
            .doesNotContain("{", "}")
            .contains("nunca peça o ID do cliente", "chame consultarPolitica", "Responda em português");
    }

    @Test
    void promptInexistenteFalhaComMensagemClara() {
        assertThatThrownBy(() -> prompts.texto("rag/nao-existe"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("prompts/rag/nao-existe.st");
    }
}
