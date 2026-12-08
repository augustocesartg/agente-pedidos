package com.exemplo.agente;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PedidoRepository extends JpaRepository<Pedido, Long> {

    List<Pedido> findByClienteIdOrderById(Long clienteId);

    List<Pedido> findByClienteIdAndStatusIgnoreCaseOrderById(Long clienteId, String status);

    // Verificação e troca de status num único UPDATE: atômico mesmo com duas requisições simultâneas
    @Modifying
    @Query("""
        update Pedido p set p.status = 'CANCELADO'
        where p.id = :pedidoId and p.clienteId = :clienteId and p.status = 'PENDENTE'
        """)
    int cancelarSePendente(@Param("clienteId") Long clienteId, @Param("pedidoId") Long pedidoId);
}
