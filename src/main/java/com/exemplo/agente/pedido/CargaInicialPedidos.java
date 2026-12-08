package com.exemplo.agente.pedido;

import java.math.BigDecimal;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

// Popula o banco com os pedidos de exemplo apenas na primeira execução
@Component
public class CargaInicialPedidos implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CargaInicialPedidos.class);

    private final PedidoRepository repository;

    public CargaInicialPedidos(PedidoRepository repository) {
        this.repository = repository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (repository.count() > 0) {
            return;
        }
        repository.saveAll(List.of(
            new Pedido(1L, 42L, StatusPedido.PENDENTE, new BigDecimal("150.00")),
            new Pedido(2L, 42L, StatusPedido.ENTREGUE, new BigDecimal("89.90")),
            new Pedido(3L, 42L, StatusPedido.PENDENTE, new BigDecimal("320.50")),
            new Pedido(4L, 7L, StatusPedido.PENDENTE, new BigDecimal("45.00"))
        ));
        log.info("Carga inicial: 4 pedidos de exemplo gravados");
    }
}
