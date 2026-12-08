package com.exemplo.agente.agente.ferramentas;

import java.util.List;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.ContextoAgente;
import com.exemplo.agente.pedido.CancelamentoService;
import com.exemplo.agente.pedido.CancelamentoService.Resultado;
import com.exemplo.agente.pedido.Pedido;
import com.exemplo.agente.pedido.PedidoRepository;
import com.exemplo.agente.pedido.StatusPedido;

/**
 * Ferramentas de pedido: adaptadores finos entre o modelo e o domínio, como um controller é para o HTTP.
 * As regras ficam no CancelamentoService; aqui só se traduz o resultado em orientação para o modelo.
 *
 * O cliente nunca é um parâmetro: vem do usuário autenticado, via ToolContext.
 * O parâmetro ToolContext é preenchido pelo Spring AI e não aparece para o modelo.
 */
@Component
public class PedidoTools {

    public static final String BUSCAR_PEDIDOS = "buscarPedidos";
    public static final String SOLICITAR_CANCELAMENTO = "solicitarCancelamento";
    public static final String CONFIRMAR_CANCELAMENTO = "confirmarCancelamento";

    /** Objeto, e não texto: o Gemini lida melhor com JSON como resultado de ferramenta. */
    public record RespostaCancelamento(CancelamentoService.Situacao situacao, String orientacao) {}

    private final PedidoRepository pedidos;
    private final CancelamentoService cancelamentos;

    public PedidoTools(PedidoRepository pedidos, CancelamentoService cancelamentos) {
        this.pedidos = pedidos;
        this.cancelamentos = cancelamentos;
    }

    // A description é o que o modelo lê para decidir se e quando chamar este método
    @Tool(name = BUSCAR_PEDIDOS, description = "Lista os pedidos do cliente atendido, podendo filtrar por status")
    public List<Pedido> buscarPedidos(
            // Texto, e não o enum: o Gemini manda "" para "sem filtro", e "" não converte para enum
            @ToolParam(description = "Status para filtrar (PENDENTE, ENTREGUE ou CANCELADO); vazio traz todos",
                required = false) String status,
            ToolContext toolContext) {
        Long clienteId = ContextoAgente.de(toolContext).clienteId();
        if (status == null || status.isBlank()) {
            return pedidos.findByClienteIdOrderById(clienteId);
        }
        // Status desconhecido não casa com nenhum pedido, como numa consulta ao banco
        return StatusPedido.doTexto(status)
            .map(s -> pedidos.findByClienteIdAndStatusOrderById(clienteId, s))
            .orElse(List.of());
    }

    @Tool(name = SOLICITAR_CANCELAMENTO, description = """
        Primeiro passo para cancelar um pedido do cliente atendido. Não cancela nada: verifica se o
        pedido pode ser cancelado e o deixa aguardando confirmação. Depois, mostre o pedido ao usuário
        e pergunte se ele confirma o cancelamento.""")
    public RespostaCancelamento solicitarCancelamento(
            @ToolParam(description = "ID do pedido a cancelar") Long pedidoId,
            ToolContext toolContext) {
        ContextoAgente ctx = ContextoAgente.de(toolContext);
        Resultado r = cancelamentos.solicitar(ctx.clienteId(), ctx.chaveConversa(), ctx.requisicaoId(), pedidoId);

        String orientacao = switch (r.situacao()) {
            case NAO_ENCONTRADO -> "Pedido %d não encontrado para este cliente.".formatted(pedidoId);
            case NAO_PODE_SER_CANCELADO -> "O pedido %d não pode ser cancelado porque está com status %s."
                .formatted(pedidoId, r.status());
            case AGUARDANDO_CONFIRMACAO -> """
                Pedido %d (valor R$ %s) pode ser cancelado e está aguardando confirmação.
                Pergunte ao usuário se ele confirma. Só chame confirmarCancelamento depois que ele responder.
                """.formatted(pedidoId, r.valor());
            default -> throw new IllegalStateException("Situação inesperada na solicitação: " + r.situacao());
        };
        return new RespostaCancelamento(r.situacao(), orientacao);
    }

    @Tool(name = CONFIRMAR_CANCELAMENTO, description = """
        Segundo passo: executa o cancelamento solicitado antes com solicitarCancelamento.
        Só chame quando o usuário tiver respondido confirmando o cancelamento.""")
    public RespostaCancelamento confirmarCancelamento(ToolContext toolContext) {
        ContextoAgente ctx = ContextoAgente.de(toolContext);
        Resultado r = cancelamentos.confirmar(ctx.clienteId(), ctx.chaveConversa(), ctx.requisicaoId());

        String orientacao = switch (r.situacao()) {
            case SEM_SOLICITACAO ->
                "Não há cancelamento aguardando confirmação nesta conversa. Use solicitarCancelamento primeiro.";
            // A regra é do domínio; o texto enfático é para o modelo não dizer que cancelou
            case CONFIRMACAO_NA_MESMA_MENSAGEM -> """
                RECUSADO: o pedido %d NÃO foi cancelado e continua PENDENTE. A confirmação precisa vir numa
                mensagem seguinte do usuário. Não diga que o pedido foi cancelado nem que está sendo processado:
                diga que ele ainda não foi cancelado e pergunte se o usuário confirma o cancelamento.
                """.formatted(r.pedidoId());
            case CANCELADO -> "Pedido %d cancelado com sucesso.".formatted(r.pedidoId());
            case STATUS_MUDOU -> "O pedido %d não pôde ser cancelado: o status dele mudou desde a solicitação."
                .formatted(r.pedidoId());
            default -> throw new IllegalStateException("Situação inesperada na confirmação: " + r.situacao());
        };
        return new RespostaCancelamento(r.situacao(), orientacao);
    }
}
