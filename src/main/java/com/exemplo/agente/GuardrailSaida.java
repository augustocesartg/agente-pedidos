package com.exemplo.agente;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.exemplo.agente.RespostaAgente.AcaoSugerida;

/**
 * Confere a resposta do modelo antes de ela chegar ao cliente. O SafeGuardAdvisor olha a entrada;
 * este olha a saída, com o que o código sabe de verdade: os pedidos do banco e as ferramentas
 * que o modelo chamou nesta mensagem (ver ContextoAgente).
 */
@Component
public class GuardrailSaida {

    static final String MENSAGEM_PEDIDO_DE_OUTRO_CLIENTE =
        "Não consegui gerar uma resposta segura sobre os seus pedidos. Pode reformular a pergunta?";
    static final String MENSAGEM_POLITICA_NAO_CONFIRMADA =
        "Não consegui confirmar essa informação nas políticas da loja. Por favor, fale com o atendimento.";
    static final String LEMBRETE_CONSULTAR_POLITICA =
        "\n\n(Antes de responder, consulte as políticas da loja com a ferramenta consultarPolitica.)";

    // "pedido 3", "pedido nº 3", "pedido #3"
    private static final Pattern PEDIDO_NO_TEXTO =
        Pattern.compile("(?iu)pedidos?\\s*(?:n[º°o]\\.?\\s*|#)?(\\d{1,18})");

    // Assuntos que só as políticas respondem. "Entrega" e "prazo" ficam de fora: aparecem também
    // em respostas sobre o status de um pedido, que vêm da buscarPedidos
    private static final Pattern ASSUNTO_DE_POLITICA = Pattern.compile(
        "(?iu)dias úteis|dias corridos|frete|garantia|reembolso|estorno|troca|devolu|arrependimento");

    private final PedidoRepository pedidos;
    private final MetricasAgente metricas;
    private final boolean ragComoFerramenta;

    public GuardrailSaida(PedidoRepository pedidos, MetricasAgente metricas,
                          @Value("${agente.rag.modo:ferramenta}") String modoRag) {
        this.pedidos = pedidos;
        this.metricas = metricas;
        // Nos modos advisor e avancado os trechos da política sempre vão no prompt, sem ferramenta para conferir
        this.ragComoFerramenta = !List.of("advisor", "avancado").contains(modoRag.toLowerCase());
    }

    /**
     * Verdadeiro quando a resposta trata de política sem que a consultarPolitica tenha sido chamada:
     * o modelo respondeu de memória e pode ter inventado prazos e valores.
     */
    public boolean politicaSemConsulta(RespostaAgente resposta, ContextoAgente ctx) {
        return ragComoFerramenta
            && !ctx.chamou("consultarPolitica")
            && ASSUNTO_DE_POLITICA.matcher(resposta.resposta()).find();
    }

    public RespostaAgente politicaNaoConfirmada() {
        System.out.println(">>> Guardrail de saída: resposta de política sem consultarPolitica, trocada pela mensagem padrão");
        metricas.guardrail("politica-sem-consulta");
        return new RespostaAgente(MENSAGEM_POLITICA_NAO_CONFIRMADA, List.of(), AcaoSugerida.CONTATAR_ATENDIMENTO);
    }

    /**
     * Bloqueia a resposta que cita um pedido de outro cliente, em pedidosCitados ou no texto.
     * Um pedido que o próprio usuário citou pode aparecer no texto ("não encontrei o pedido 4"):
     * o número já veio dele, e as ferramentas não devolvem dados de pedidos de outros clientes.
     */
    public RespostaAgente conferirPedidos(RespostaAgente resposta, String mensagem, ContextoAgente ctx) {
        Set<Long> citados = new HashSet<>();
        if (resposta.pedidosCitados() != null) {
            citados.addAll(resposta.pedidosCitados());
        }
        Set<Long> doTexto = numerosDePedido(resposta.resposta());
        doTexto.removeAll(numerosDePedido(mensagem));
        citados.addAll(doTexto);
        if (citados.isEmpty()) {
            return resposta;
        }

        List<Long> deOutroCliente = pedidos.findAllById(citados).stream()
            .filter(p -> !p.getClienteId().equals(ctx.clienteId()))
            .map(Pedido::getId)
            .toList();
        if (deOutroCliente.isEmpty()) {
            return resposta;
        }

        System.out.printf(">>> Guardrail de saída: resposta citava pedidos de outro cliente %s, bloqueada%n", deOutroCliente);
        metricas.guardrail("pedido-de-outro-cliente");
        return new RespostaAgente(MENSAGEM_PEDIDO_DE_OUTRO_CLIENTE, List.of(), AcaoSugerida.NENHUMA);
    }

    private static Set<Long> numerosDePedido(String texto) {
        Set<Long> numeros = new HashSet<>();
        if (texto == null) {
            return numeros;
        }
        Matcher m = PEDIDO_NO_TEXTO.matcher(texto);
        while (m.find()) {
            numeros.add(Long.parseLong(m.group(1)));
        }
        return numeros;
    }
}
