package com.varcal.cheermanager.repository.Tesoreria;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;

public interface CuentaDineroRepository extends JpaRepository<CuentaDinero, Integer> {
    List<CuentaDinero> findAllByOrderByNombreAsc();
    Optional<CuentaDinero> findByNombreIgnoreCase(String nombre);
}
