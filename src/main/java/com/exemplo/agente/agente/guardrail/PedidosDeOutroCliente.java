package com.exemplo.agente.agente.guardrail;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.RespostaAgente;
import com.exemplo.agente.agente.RespostaAgente.AcaoSugerida;
import com.exemplo.agente.agente.Turno;
import com.exemplo.agente.observabilidade.MetricasAgente;
import com.exemplo.agente.pedido.Pedido;
import com.exemplo.agente.pedido.PedidoRepository;

/**
 * Bloqueia a resposta que cita um pedido de outro cliente, em pedidosCitados ou no texto. As ferramentas
 * já isolam os clientes; esta é a segunda camada, conferida contra o banco.
 *
 * Um pedido que o próprio usuário citou pode aparecer no texto ("não encontrei o pedido 4"):
 * o número já veio dele, e as ferramentas não devolvem dados de pedidos de outros clientes.
 */
@Component
@Order(2)
public class PedidosDeOutroCliente implements PosProcessadorResposta {

    private static final Logger log = LoggerFactory.getLogger(PedidosDeOutroCliente.class);

    public static final String MENSAGEM =
        "Não consegui gerar uma resposta segura sobre os seus pedidos. Pode reformular a pergunta?";

    // "pedido 3", "pedido nº 3", "pedido #3"
    private static final Pattern PEDIDO_NO_TEXTO =
        Pattern.compile("(?iu)pedidos?\\s*(?:n[º°o]\\.?\\s*|#)?(\\d{1,18})");

    private final PedidoRepository pedidos;
    private final MetricasAgente metricas;

    public PedidosDeOutroCliente(PedidoRepository pedidos, MetricasAgente metricas) {
        this.pedidos = pedidos;
        this.metricas = metricas;
    }

    @Override
    public RespostaAgente processar(RespostaAgente resposta, Turno turno) {
        Set<Long> citados = new HashSet<>();
        if (resposta.pedidosCitados() != null) {
            citados.addAll(resposta.pedidosCitados());
        }
        Set<Long> doTexto = numerosDePedido(resposta.resposta());
        doTexto.removeAll(numerosDePedido(turno.mensagem()));
        citados.addAll(doTexto);
        if (citados.isEmpty()) {
            return resposta;
        }

        Long cliente = turno.contexto().clienteId();
        List<Long> deOutroCliente = pedidos.findAllById(citados).stream()
            .filter(p -> !p.pertenceA(cliente))
            .map(Pedido::getId)
            .toList();
        if (deOutroCliente.isEmpty()) {
            return resposta;
        }

        log.warn("Guardrail de saída: resposta citava pedidos de outro cliente {}, bloqueada", deOutroCliente);
        metricas.guardrail("pedido-de-outro-cliente");
        return new RespostaAgente(MENSAGEM, List.of(), AcaoSugerida.NENHUMA);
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
