package com.varcal.cheermanager.repository.Gastos;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Gastos.GastoRecurrente;

public interface GastoRecurrenteRepository extends JpaRepository<GastoRecurrente, Integer> {
    List<GastoRecurrente> findAllByOrderByIdDesc();

    List<GastoRecurrente> findByActivaTrue();
}
