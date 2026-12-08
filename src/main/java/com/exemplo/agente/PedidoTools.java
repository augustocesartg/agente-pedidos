package com.exemplo.agente;

import java.util.List;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ferramentas do agente. O cliente nunca é um parâmetro: vem do usuário autenticado, via ToolContext.
 * O parâmetro ToolContext é preenchido pelo Spring AI e não aparece para o modelo.
 */
@Component
public class PedidoTools {

    private final PedidoRepository repository;
    private final CancelamentosPendentes pendentes;

    public PedidoTools(PedidoRepository repository, CancelamentosPendentes pendentes) {
        this.repository = repository;
        this.pendentes = pendentes;
    }

    // A description é o que o modelo lê para decidir se e quando chamar este método
    @Tool(description = "Lista os pedidos do cliente atendido, podendo filtrar por status (PENDENTE, ENTREGUE, CANCELADO)")
    public List<Pedido> buscarPedidos(
            @ToolParam(description = "Status para filtrar; vazio traz todos", required = false) String status,
            ToolContext toolContext) {

        ContextoAgente ctx = ContextoAgente.de(toolContext);
        ctx.registrarFerramenta("buscarPedidos");
        Long clienteId = ctx.clienteId();
        System.out.printf(">>> Ferramenta chamada pelo modelo: buscarPedidos(status=%s) [cliente %d]%n", status, clienteId);

        if (status == null || status.isBlank()) {
            return repository.findByClienteIdOrderById(clienteId);
        }
        return repository.findByClienteIdAndStatusIgnoreCaseOrderById(clienteId, status);
    }

    @Tool(description = """
        Primeiro passo para cancelar um pedido do cliente atendido. Não cancela nada: verifica se o
        pedido pode ser cancelado e o deixa aguardando confirmação. Depois, mostre o pedido ao usuário
        e pergunte se ele confirma o cancelamento.""")
    public String solicitarCancelamento(
            @ToolParam(description = "ID do pedido a cancelar") Long pedidoId,
            ToolContext toolContext) {

        ContextoAgente ctx = ContextoAgente.de(toolContext);
        ctx.registrarFerramenta("solicitarCancelamento");
        System.out.printf(">>> Ferramenta chamada pelo modelo: solicitarCancelamento(pedidoId=%d) [cliente %d]%n",
            pedidoId, ctx.clienteId());

        Pedido pedido = repository.findById(pedidoId)
            .filter(p -> p.getClienteId().equals(ctx.clienteId()))
            .orElse(null);
        if (pedido == null) {
            return "Pedido %d não encontrado para este cliente.".formatted(pedidoId);
        }
        if (!Pedido.PENDENTE.equals(pedido.getStatus())) {
            return "O pedido %d não pode ser cancelado porque está com status %s.".formatted(pedidoId, pedido.getStatus());
        }

        pendentes.registrar(ctx, pedidoId);
        return """
            Pedido %d (valor R$ %s) pode ser cancelado e está aguardando confirmação.
            Pergunte ao usuário se ele confirma. Só chame confirmarCancelamento depois que ele responder.
            """.formatted(pedidoId, pedido.getValor());
    }

    @Tool(description = """
        Segundo passo: executa o cancelamento solicitado antes com solicitarCancelamento.
        Só chame quando o usuário tiver respondido confirmando o cancelamento.""")
    @Transactional
    public String confirmarCancelamento(ToolContext toolContext) {
        ContextoAgente ctx = ContextoAgente.de(toolContext);
        ctx.registrarFerramenta("confirmarCancelamento");
        System.out.printf(">>> Ferramenta chamada pelo modelo: confirmarCancelamento() [cliente %d]%n", ctx.clienteId());

        var pendente = pendentes.buscar(ctx).orElse(null);
        if (pendente == null) {
            return "Não há cancelamento aguardando confirmação nesta conversa. Use solicitarCancelamento primeiro.";
        }
        // A garantia está aqui: na mesma mensagem em que foi solicitado, o cancelamento não pode ser confirmado
        if (pendente.requisicaoId().equals(ctx.requisicaoId())) {
            return """
                RECUSADO: o pedido %d NÃO foi cancelado e continua PENDENTE. A confirmação precisa vir numa
                mensagem seguinte do usuário. Não diga que o pedido foi cancelado nem que está sendo processado:
                diga que ele ainda não foi cancelado e pergunte se o usuário confirma o cancelamento.
                """.formatted(pendente.pedidoId());
        }

        pendentes.remover(ctx);
        if (repository.cancelarSePendente(ctx.clienteId(), pendente.pedidoId()) == 1) {
            return "Pedido %d cancelado com sucesso.".formatted(pendente.pedidoId());
        }
        return "O pedido %d não pôde ser cancelado: o status dele mudou desde a solicitação.".formatted(pendente.pedidoId());
    }
}
