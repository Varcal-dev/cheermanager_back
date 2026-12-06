package com.varcal.cheermanager.testsupport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Costos.DistribucionCosto;
import com.varcal.cheermanager.Models.Eventos.Evento;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import com.varcal.cheermanager.repository.Costos.CentroCostoRepository;
import com.varcal.cheermanager.repository.Costos.DistribucionCostoRepository;
import com.varcal.cheermanager.repository.Eventos.EventoRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** CentroCostoService REAL sobre repositorios en memoria. Grupos 1 y 2 y evento 1 existen. */
public final class CentrosFalsos {
    public final List<CentroCosto> centros = new ArrayList<>();
    public final List<DistribucionCosto> distribuciones = new ArrayList<>();
    public final CentroCostoService servicio;
    public final EventoRepository eventoRepo;
    private int seq = 1;

    public CentrosFalsos() {
        var centroRepo = Fakes.proxy(CentroCostoRepository.class, new Repo()
                .on("save", a -> guardar((CentroCosto) a[0]))
                .on("saveAndFlush", a -> guardar((CentroCosto) a[0]))
                .on("findById", a -> centros.stream().filter(c -> c.getId().equals(a[0])).findFirst())
                .on("findAll", a -> List.copyOf(centros))
                .on("findAllByOrderByNombreAsc", a -> centros.stream().sorted(Comparator.comparing(CentroCosto::getNombre)).toList())
                .on("findByNombreIgnoreCase", a -> centros.stream().filter(c -> c.getNombre().equalsIgnoreCase((String) a[0])).findFirst())
                .on("findFirstByTipoAndGrupoId", a -> centros.stream().filter(c -> c.getTipo().equals(a[0]) && a[1].equals(c.getGrupoId())).findFirst())
                .on("findFirstByTipoAndEventoId", a -> centros.stream().filter(c -> c.getTipo().equals(a[0]) && a[1].equals(c.getEventoId())).findFirst())
                .on("findFirstByTipo", a -> centros.stream().filter(c -> c.getTipo().equals(a[0])).findFirst())
                .on("existsByTipo", a -> centros.stream().anyMatch(c -> c.getTipo().equals(a[0]))));
        var distRepo = Fakes.proxy(DistribucionCostoRepository.class, new Repo()
                .on("save", a -> {
                    DistribucionCosto d = (DistribucionCosto) a[0];
                    if (d.getId() == null) { d.setId(seq++); distribuciones.add(d); }
                    return d;
                })
                .on("flush", a -> null)
                .on("deleteAll", a -> { distribuciones.removeAll((java.util.Collection<?>) a[0]); return null; })
                .on("findByEntidadTipoAndEntidadIdOrderByIdAsc", a -> distribuciones.stream()
                        .filter(d -> d.getEntidadTipo().equals(a[0]) && d.getEntidadId().equals(a[1])).sorted(Comparator.comparing(DistribucionCosto::getId)).toList()));
        var grupoRepo = Fakes.proxy(GrupoEntrenamientoRepository.class, new Repo()
                .on("existsById", a -> a[0].equals(1) || a[0].equals(2))
                .on("findById", a -> {
                    if (!(a[0].equals(1) || a[0].equals(2))) return java.util.Optional.empty();
                    GrupoEntrenamiento g = new GrupoEntrenamiento();
                    g.setId((Integer) a[0]);
                    g.setNombre("Grupo " + a[0]);
                    return java.util.Optional.of(g);
                }));
        eventoRepo = Fakes.proxy(EventoRepository.class, new Repo()
                .on("existsById", a -> a[0].equals(1))
                .on("findById", a -> {
                    if (!a[0].equals(1)) return java.util.Optional.empty();
                    Evento e = new Evento();
                    e.setId(1);
                    e.setNombre("Nacional");
                    return java.util.Optional.of(e);
                }));
        servicio = new CentroCostoService(centroRepo, distRepo, grupoRepo, eventoRepo);
    }

    private CentroCosto guardar(CentroCosto c) {
        if (c.getId() == null) { c.setId(seq++); centros.add(c); }
        return c;
    }

    /** Crea un centro activo de tipo OTRO y devuelve su id. */
    public Integer centro(String nombre) {
        return servicio.crear(new CentroCostoService.CentroRequest(nombre, "OTRO", null, null, true)).id();
    }
}
