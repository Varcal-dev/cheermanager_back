package com.varcal.cheermanager.repository.Financiero;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Financiero.PedidoUniforme;

public interface PedidoUniformeRepository extends JpaRepository<PedidoUniforme, Integer> {
    /** Bloquea el pedido mientras se factura, para que dos cobros simultaneos no dupliquen las cuotas. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PedidoUniforme p WHERE p.id = :id")
    Optional<PedidoUniforme> findByIdForUpdate(@Param("id") Integer id);

    List<PedidoUniforme> findAllByOrderByFechaCreacionDescIdDesc();
}
