package com.varcal.cheermanager.Service.Gastos;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.Soporte;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.SoporteRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** Repositorios en memoria de terceros, categorias y soportes. Cada fila lleva el club al que pertenece (simula @TenantId). */
final class GastosFalsos {
    final List<Tercero> terceros = new ArrayList<>();
    final List<CategoriaGasto> categorias = new ArrayList<>();
    final List<Soporte> soportes = new ArrayList<>();
    final List<Integer> personasDelClub = new ArrayList<>();
    final List<Integer> movimientosDelClub = new ArrayList<>();
    /** Club "autenticado" de la prueba. Los soportes de otro club no se ven. */
    int club = 1;
    final java.util.Map<Object, Integer> clubDe = new java.util.IdentityHashMap<>();
    private int seq = 1;

    final TerceroRepository terceroRepo = Fakes.proxy(TerceroRepository.class, new Repo()
            .on("save", a -> { Tercero t = (Tercero) a[0]; if (t.getId() == null) { t.setId(seq++); terceros.add(t); clubDe.put(t, club); } return t; })
            .on("findById", a -> terceros.stream().filter(t -> t.getId().equals(a[0]) && clubDe.get(t) == club).findFirst())
            .on("existsById", a -> terceros.stream().anyMatch(t -> t.getId().equals(a[0]) && clubDe.get(t) == club))
            .on("findByTipoDocumentoAndNumeroDocumento", a -> terceros.stream().filter(t -> clubDe.get(t) == club
                    && t.getTipoDocumento().equals(a[0]) && t.getNumeroDocumento().equals(a[1])).findFirst()));

    final CategoriaGastoRepository categoriaRepo = Fakes.proxy(CategoriaGastoRepository.class, new Repo()
            .on("save", a -> { CategoriaGasto c = (CategoriaGasto) a[0]; if (c.getId() == null) { c.setId(seq++); categorias.add(c); clubDe.put(c, club); } return c; })
            .on("findById", a -> categorias.stream().filter(c -> c.getId().equals(a[0]) && clubDe.get(c) == club).findFirst())
            .on("findAll", a -> categorias.stream().filter(c -> clubDe.get(c) == club).toList())
            .on("findAllByOrderByNombreAsc", a -> categorias.stream().filter(c -> clubDe.get(c) == club)
                    .sorted(java.util.Comparator.comparing(CategoriaGasto::getNombre)).toList())
            .on("findByNombreIgnoreCase", a -> categorias.stream().filter(c -> clubDe.get(c) == club
                    && c.getNombre().equalsIgnoreCase((String) a[0])).findFirst())
            .on("findByPadreId", a -> categorias.stream().filter(c -> clubDe.get(c) == club && a[0].equals(c.getPadreId())).toList()));

    final SoporteRepository soporteRepo = Fakes.proxy(SoporteRepository.class, new Repo()
            .on("save", a -> guardarSoporte((Soporte) a[0]))
            .on("saveAndFlush", a -> guardarSoporte((Soporte) a[0]))
            .on("findById", a -> soportes.stream().filter(s -> s.getId().equals(a[0]) && clubDe.get(s) == club).findFirst())
            .on("findByEntidadTipoAndEntidadIdOrderByIdDesc", a -> soportes.stream().filter(s -> clubDe.get(s) == club
                    && s.getEntidadTipo().equals(a[0]) && s.getEntidadId().equals(a[1]))
                    .sorted((x, y) -> y.getId() - x.getId()).toList()));

    final PersonaRepository personaRepo = Fakes.proxy(PersonaRepository.class, new Repo()
            .on("existsById", a -> personasDelClub.contains(a[0])));

    final MovimientoDineroRepository movimientoRepo = Fakes.proxy(MovimientoDineroRepository.class, new Repo()
            .on("existsById", a -> movimientosDelClub.contains(a[0])));

    final java.util.List<Integer> obligacionesDelClub = new ArrayList<>();
    final com.varcal.cheermanager.repository.Gastos.ObligacionRepository obligacionRepoSimple = Fakes.proxy(
            com.varcal.cheermanager.repository.Gastos.ObligacionRepository.class,
            new Repo().on("existsById", a -> obligacionesDelClub.contains(a[0])));

    private Soporte guardarSoporte(Soporte s) {
        if (s.getId() == null) { s.setId(seq++); soportes.add(s); clubDe.put(s, club); }
        return s;
    }

    @SuppressWarnings("unused")
    private static <T> Optional<T> primero(List<T> l) { return l.stream().findFirst(); }
}
