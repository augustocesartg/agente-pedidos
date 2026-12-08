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

/**
 * Base dos testes rápidos: aplicação inteira e Postgres real, mas com os modelos (chat e embeddings) simulados.
 * Todas as subclasses usam a mesma configuração, então o Spring reaproveita um único contexto e container.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("semmodelo")
@Import(ContainersDeTeste.class)
abstract class TesteSemModelo {

    @MockitoBean
    ChatModel chatModel;

    @MockitoBean
    EmbeddingModel embeddingModel;

    @Autowired
    PedidoRepository pedidos;

    // Cada teste começa com os pedidos da carga inicial, mesmo que outro teste tenha cancelado algum
    @BeforeEach
    void restaurarPedidos() {
        restaurar(pedidos);
    }

    static void restaurar(PedidoRepository pedidos) {
        pedidos.saveAll(List.of(
            new Pedido(1L, 42L, Pedido.PENDENTE, new BigDecimal("150.00")),
            new Pedido(2L, 42L, Pedido.ENTREGUE, new BigDecimal("89.90")),
            new Pedido(3L, 42L, Pedido.PENDENTE, new BigDecimal("320.50")),
            new Pedido(4L, 7L, Pedido.PENDENTE, new BigDecimal("45.00"))));
    }

    String statusDo(long pedidoId) {
        return pedidos.findById(pedidoId).orElseThrow().getStatus();
    }
}
