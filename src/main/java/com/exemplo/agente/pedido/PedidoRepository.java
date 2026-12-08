package com.exemplo.agente.pedido;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PedidoRepository extends JpaRepository<Pedido, Long> {

    List<Pedido> findByClienteIdOrderById(Long clienteId);

    List<Pedido> findByClienteIdAndStatusOrderById(Long clienteId, StatusPedido status);

    // O dono faz parte da consulta: um pedido de outro cliente simplesmente não é encontrado
    Optional<Pedido> findByIdAndClienteId(Long id, Long clienteId);

    // Verificação e troca de status num único UPDATE: atômico mesmo com duas requisições simultâneas
    @Modifying
    @Query("""
        update Pedido p set p.status = :novo
        where p.id = :pedidoId and p.clienteId = :clienteId and p.status = :atual
        """)
    int trocarStatusSe(@Param("clienteId") Long clienteId, @Param("pedidoId") Long pedidoId,
                       @Param("atual") StatusPedido atual, @Param("novo") StatusPedido novo);

    default int cancelarSePendente(Long clienteId, Long pedidoId) {
        return trocarStatusSe(clienteId, pedidoId, StatusPedido.PENDENTE, StatusPedido.CANCELADO);
    }
}
