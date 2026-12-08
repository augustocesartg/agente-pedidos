package com.exemplo.agente;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.exemplo.agente.pedido.Pedido;
import com.exemplo.agente.pedido.PedidoRepository;
import com.exemplo.agente.pedido.StatusPedido;

/**
 * Base dos testes rápidos: aplicação inteira e Postgres real, mas com os modelos (chat e embeddings) simulados.
 * Todas as subclasses usam a mesma configuração, então o Spring reaproveita um único contexto e container.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("semmodelo")
@Import(ContainersDeTeste.class)
public abstract class TesteSemModelo {

    @MockitoBean
    protected ChatModel chatModel;

    @MockitoBean
    protected EmbeddingModel embeddingModel;

    @Autowired
    protected PedidoRepository pedidos;

    // Cada teste começa com os pedidos da carga inicial, mesmo que outro teste tenha cancelado algum
    @BeforeEach
    void restaurarPedidos() {
        restaurar(pedidos);
    }

    public static void restaurar(PedidoRepository pedidos) {
        pedidos.saveAll(List.of(
            new Pedido(1L, 42L, StatusPedido.PENDENTE, new BigDecimal("150.00")),
            new Pedido(2L, 42L, StatusPedido.ENTREGUE, new BigDecimal("89.90")),
            new Pedido(3L, 42L, StatusPedido.PENDENTE, new BigDecimal("320.50")),
            new Pedido(4L, 7L, StatusPedido.PENDENTE, new BigDecimal("45.00"))));
    }

    protected StatusPedido statusDo(long pedidoId) {
        return pedidos.findById(pedidoId).orElseThrow().getStatus();
    }
}
