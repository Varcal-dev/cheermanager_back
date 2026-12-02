package com.varcal.cheermanager.repository.Tesoreria;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Tesoreria.MetodoPagoCuenta;

public interface MetodoPagoCuentaRepository extends JpaRepository<MetodoPagoCuenta, Integer> {
    Optional<MetodoPagoCuenta> findByMetodoPagoId(Integer metodoPagoId);
    List<MetodoPagoCuenta> findByCuentaId(Integer cuentaId);
}
