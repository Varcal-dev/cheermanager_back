package com.varcal.cheermanager.Service.Costos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Costos.DistribucionCosto;
import com.varcal.cheermanager.repository.Costos.CentroCostoRepository;
import com.varcal.cheermanager.repository.Costos.DistribucionCostoRepository;
import com.varcal.cheermanager.repository.Eventos.EventoRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;

/**
 * Centros de costo y reparto de gastos (F2 2.1). Un gasto se reparte entre uno o varios centros, por porcentaje o por
 * valor, y el reparto siempre suma el total del gasto (los centavos sobrantes se asignan a la linea mayor). Un gasto sin
 * lineas queda «sin asignar». Una plantilla recurrente guarda su reparto por porcentaje y cada gasto que genera lo hereda.
 * Informe de gestion, no contable.
 */
@Service
public class CentroCostoService {
    public static final int MAX_LINEAS = 20;
    public static final String ADMINISTRACION = "Administración";
    private static final BigDecimal CIEN = new BigDecimal("100");

    public record CentroRequest(String nombre, String tipo, Integer grupoId, Integer eventoId, Boolean activo) {
    }

    public record CentroDTO(Integer id, String nombre, String tipo, Integer grupoId, String grupoNombre, Integer eventoId,
                            String eventoNombre, Boolean activo) {
    }

    /** Una linea del reparto: o porcentaje o valor (no ambos, y todas las lineas del mismo modo). */
    public record LineaRequest(Integer centroId, BigDecimal porcentaje, BigDecimal valor) {
    }

    public record LineaDTO(Integer centroId, String centroNombre, BigDecimal porcentaje, BigDecimal valor) {
    }

    public record Reparto(String entidadTipo, Integer entidadId, BigDecimal total, List<LineaDTO> lineas, BigDecimal sinAsignar) {
    }

    private final CentroCostoRepository centros;
    private final DistribucionCostoRepository distribuciones;
    private final GrupoEntrenamientoRepository grupos;
    private final EventoRepository eventos;

    public CentroCostoService(CentroCostoRepository centros, DistribucionCostoRepository distribuciones,
                              GrupoEntrenamientoRepository grupos, EventoRepository eventos) {
        this.centros = centros;
        this.distribuciones = distribuciones;
        this.grupos = grupos;
        this.eventos = eventos;
    }

    // ---------------- Catalogo ----------------

    /** Los clubes nuevos no se siembran aparte: «Administración» se crea la primera vez que se lista el catalogo. */
    @Transactional
    public List<CentroDTO> listar() {
        asegurarAdministracion();
        return centros.findAllByOrderByNombreAsc().stream().map(this::aDto).toList();
    }

    private void asegurarAdministracion() {
        if (centros.existsByTipo(CentroCosto.ADMINISTRACION)) return;
        CentroCosto c = new CentroCosto();
        c.setNombre(ADMINISTRACION);
        c.setTipo(CentroCosto.ADMINISTRACION);
        c.setActivo(Boolean.TRUE);
        c.setCreadoEn(LocalDateTime.now());
        try {
            centros.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            // otra peticion lo creo al mismo tiempo: no pasa nada
        }
    }

    @Transactional
    public CentroDTO crear(CentroRequest req) {
        CentroCosto c = new CentroCosto();
        aplicar(c, req);
        c.setActivo(req.activo() == null || req.activo());
        c.setCreadoEn(LocalDateTime.now());
        return aDto(centros.save(c));
    }

    @Transactional
    public CentroDTO actualizar(Integer id, CentroRequest req) {
        CentroCosto c = centros.findById(id == null ? -1 : id).orElseThrow(() -> new IllegalArgumentException("Centro de costo no encontrado"));
        aplicar(c, req);
        if (req.activo() != null) c.setActivo(req.activo());
        return aDto(centros.save(c));
    }

    private void aplicar(CentroCosto c, CentroRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del centro de costo");
        String nombre = req.nombre() == null ? "" : req.nombre().trim();
        if (nombre.length() < 2 || nombre.length() > 80) throw new IllegalArgumentException("El nombre es obligatorio (entre 2 y 80 caracteres)");
        String tipo = req.tipo() == null ? "" : req.tipo().trim().toUpperCase();
        if (!CentroCosto.TIPOS.contains(tipo)) throw new IllegalArgumentException("Tipo de centro no válido");
        centros.findByNombreIgnoreCase(nombre).ifPresent(otro -> {
            if (!otro.getId().equals(c.getId())) throw new IllegalArgumentException("Ya existe un centro llamado «" + otro.getNombre() + "»");
        });
        if (req.grupoId() != null && !CentroCosto.GRUPO.equals(tipo)) throw new IllegalArgumentException("Solo un centro de tipo GRUPO se vincula a un grupo");
        if (req.eventoId() != null && !CentroCosto.EVENTO.equals(tipo)) throw new IllegalArgumentException("Solo un centro de tipo EVENTO se vincula a un evento");
        if (req.grupoId() != null && !grupos.existsById(req.grupoId())) throw new IllegalArgumentException("El grupo no existe en este club");
        if (req.eventoId() != null && !eventos.existsById(req.eventoId())) throw new IllegalArgumentException("El evento no existe en este club");
        if (CentroCosto.ADMINISTRACION.equals(tipo) && c.getId() == null && centros.existsByTipo(CentroCosto.ADMINISTRACION)) {
            throw new IllegalArgumentException("El club ya tiene su centro de administración");
        }
        c.setNombre(nombre);
        c.setTipo(tipo);
        c.setGrupoId(req.grupoId());
        c.setEventoId(req.eventoId());
    }

    private CentroDTO aDto(CentroCosto c) {
        String g = c.getGrupoId() == null ? null : grupos.findById(c.getGrupoId()).map(x -> x.getNombre()).orElse(null);
        String e = c.getEventoId() == null ? null : eventos.findById(c.getEventoId()).map(x -> x.getNombre()).orElse(null);
        return new CentroDTO(c.getId(), c.getNombre(), c.getTipo(), c.getGrupoId(), g, c.getEventoId(), e, c.getActivo());
    }

    // ---------------- Reparto ----------------

    @Transactional(readOnly = true)
    public Reparto obtener(String entidadTipo, Integer entidadId, BigDecimal total) {
        List<DistribucionCosto> ds = distribuciones.findByEntidadTipoAndEntidadIdOrderByIdAsc(entidadTipo, entidadId);
        Map<Integer, String> nombres = new HashMap<>();
        centros.findAll().forEach(c -> nombres.put(c.getId(), c.getNombre()));
        List<LineaDTO> lineas = ds.stream().map(d -> new LineaDTO(d.getCentroId(), nombres.get(d.getCentroId()), d.getPorcentaje(), d.getValor())).toList();
        BigDecimal asignado = ds.stream().map(d -> d.getValor() == null ? BigDecimal.ZERO : d.getValor()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal sin = total == null ? null : total.subtract(asignado);
        return new Reparto(entidadTipo, entidadId, total, lineas, sin);
    }

    /**
     * Reemplaza el reparto. Sin lineas, lo quita (el gasto queda sin asignar). Para OBLIGACION el total es el del gasto;
     * para RECURRENTE es null y solo se admite porcentaje.
     */
    @Transactional
    public Reparto reemplazar(String entidadTipo, Integer entidadId, BigDecimal total, List<LineaRequest> lineas) {
        List<DistribucionCosto> previas = distribuciones.findByEntidadTipoAndEntidadIdOrderByIdAsc(entidadTipo, entidadId);
        if (!previas.isEmpty()) {
            distribuciones.deleteAll(previas);
            distribuciones.flush();
        }
        if (lineas == null || lineas.isEmpty()) return obtener(entidadTipo, entidadId, total);
        for (DistribucionCosto d : calcular(entidadTipo, entidadId, total, lineas)) distribuciones.save(d);
        distribuciones.flush();
        return obtener(entidadTipo, entidadId, total);
    }

    List<DistribucionCosto> calcular(String entidadTipo, Integer entidadId, BigDecimal total, List<LineaRequest> lineas) {
        boolean plantilla = DistribucionCosto.RECURRENTE.equals(entidadTipo);
        if (lineas.size() > MAX_LINEAS) throw new IllegalArgumentException("Un reparto admite máximo " + MAX_LINEAS + " centros");
        if (!plantilla && (total == null || total.signum() <= 0)) throw new IllegalArgumentException("El gasto debe tener un total mayor que cero para repartirlo");
        Set<Integer> vistos = new HashSet<>();
        boolean porPorcentaje = lineas.get(0).porcentaje() != null;
        for (LineaRequest l : lineas) {
            if (l == null || l.centroId() == null) throw new IllegalArgumentException("Cada línea del reparto necesita un centro");
            if (!vistos.add(l.centroId())) throw new IllegalArgumentException("Un centro no puede repetirse en el reparto");
            if ((l.porcentaje() != null) == (l.valor() != null)) {
                throw new IllegalArgumentException("Cada línea lleva el porcentaje o el valor, no ambos");
            }
            if ((l.porcentaje() != null) != porPorcentaje) throw new IllegalArgumentException("Todas las líneas deben ir por porcentaje o todas por valor");
            CentroCosto c = centros.findById(l.centroId()).orElseThrow(() -> new IllegalArgumentException("El centro de costo no existe en este club"));
            if (!Boolean.TRUE.equals(c.getActivo())) throw new IllegalArgumentException("El centro «" + c.getNombre() + "» está inactivo");
        }
        if (plantilla && !porPorcentaje) throw new IllegalArgumentException("En una plantilla recurrente el reparto es por porcentaje");

        List<DistribucionCosto> salida = new ArrayList<>();
        if (porPorcentaje) {
            BigDecimal suma = BigDecimal.ZERO;
            for (LineaRequest l : lineas) {
                BigDecimal p = l.porcentaje();
                if (p.signum() <= 0 || p.compareTo(CIEN) > 0 || p.stripTrailingZeros().scale() > 4) {
                    throw new IllegalArgumentException("Cada porcentaje debe ser mayor que 0 y hasta 100, con máximo 4 decimales");
                }
                suma = suma.add(p);
            }
            if (suma.compareTo(CIEN) != 0) throw new IllegalArgumentException("Los porcentajes suman " + suma.stripTrailingZeros().toPlainString() + " % y deben sumar 100 %");
            for (LineaRequest l : lineas) salida.add(linea(entidadTipo, entidadId, l.centroId(), l.porcentaje().setScale(4, RoundingMode.UNNECESSARY), null));
            if (!plantilla) asignarValores(salida, total);
        } else {
            BigDecimal suma = BigDecimal.ZERO;
            for (LineaRequest l : lineas) {
                if (l.valor().signum() <= 0 || l.valor().stripTrailingZeros().scale() > 2) {
                    throw new IllegalArgumentException("Cada valor debe ser mayor que cero, con máximo 2 decimales");
                }
                suma = suma.add(l.valor());
            }
            if (suma.compareTo(total) != 0) {
                throw new IllegalArgumentException("El reparto suma " + suma.toPlainString() + " y el gasto vale " + total.toPlainString());
            }
            for (LineaRequest l : lineas) {
                BigDecimal pct = l.valor().multiply(CIEN).divide(total, 4, RoundingMode.HALF_UP);
                salida.add(linea(entidadTipo, entidadId, l.centroId(), pct, l.valor().setScale(2, RoundingMode.UNNECESSARY)));
            }
        }
        return salida;
    }

    private static DistribucionCosto linea(String tipo, Integer id, Integer centroId, BigDecimal pct, BigDecimal valor) {
        DistribucionCosto d = new DistribucionCosto();
        d.setEntidadTipo(tipo);
        d.setEntidadId(id);
        d.setCentroId(centroId);
        d.setPorcentaje(pct);
        d.setValor(valor);
        return d;
    }

    /** valor = total * porcentaje, a 2 decimales; los centavos que sobran o faltan van a la linea mayor: la suma es exacta. */
    static void asignarValores(List<DistribucionCosto> ds, BigDecimal total) {
        BigDecimal suma = BigDecimal.ZERO;
        for (DistribucionCosto d : ds) {
            d.setValor(total.multiply(d.getPorcentaje()).divide(CIEN, 2, RoundingMode.HALF_UP));
            suma = suma.add(d.getValor());
        }
        BigDecimal resto = total.setScale(2, RoundingMode.HALF_UP).subtract(suma);
        if (resto.signum() != 0) {
            DistribucionCosto mayor = ds.stream().max(Comparator.comparing(DistribucionCosto::getPorcentaje)).orElseThrow();
            mayor.setValor(mayor.getValor().add(resto));
        }
    }

    /** Si el total del gasto cambia (el que aprueba ajusta el valor), el reparto se recalcula con los mismos porcentajes. */
    @Transactional
    public void reescalar(Integer obligacionId, BigDecimal total) {
        reescalar(DistribucionCosto.OBLIGACION, obligacionId, total);
    }

    /** Igual para cualquier entidad (p. ej. una factura cuyo total cambia por un cambio de plan). */
    @Transactional
    public void reescalar(String entidadTipo, Integer entidadId, BigDecimal total) {
        List<DistribucionCosto> ds = distribuciones.findByEntidadTipoAndEntidadIdOrderByIdAsc(entidadTipo, entidadId);
        if (ds.isEmpty()) return;
        asignarValores(ds, total);
        ds.forEach(distribuciones::save);
        distribuciones.flush();
    }

    /** Copia el reparto de la plantilla al gasto que acaba de generar. Un centro desactivado despues se conserva igual. */
    @Transactional
    public void heredarDePlantilla(Integer recurrenteId, Integer obligacionId, BigDecimal total) {
        List<DistribucionCosto> plantilla = distribuciones.findByEntidadTipoAndEntidadIdOrderByIdAsc(DistribucionCosto.RECURRENTE, recurrenteId);
        if (plantilla.isEmpty()) return;
        List<DistribucionCosto> copia = new ArrayList<>();
        for (DistribucionCosto p : plantilla) copia.add(linea(DistribucionCosto.OBLIGACION, obligacionId, p.getCentroId(), p.getPorcentaje(), null));
        asignarValores(copia, total);
        copia.forEach(distribuciones::save);
    }

    // ---------------- Asignacion automatica (F2 2.2) ----------------

    /** Centro de administracion del club (se crea si falta). */
    @Transactional
    public CentroCosto centroAdministracion() {
        asegurarAdministracion();
        return centros.findFirstByTipo(CentroCosto.ADMINISTRACION).orElseThrow();
    }

    /** Centro del grupo; si todavia no tiene, se crea con el nombre del grupo. */
    @Transactional
    public CentroCosto centroDeGrupo(Integer grupoId, String nombreGrupo) {
        return centros.findFirstByTipoAndGrupoId(CentroCosto.GRUPO, grupoId)
                .orElseGet(() -> crearVinculado(nombreGrupo, CentroCosto.GRUPO, grupoId, null));
    }

    /** Centro del evento; si todavia no tiene, se crea con el nombre del evento. */
    @Transactional
    public CentroCosto centroDeEvento(Integer eventoId, String nombreEvento) {
        return centros.findFirstByTipoAndEventoId(CentroCosto.EVENTO, eventoId)
                .orElseGet(() -> crearVinculado(nombreEvento, CentroCosto.EVENTO, null, eventoId));
    }

    private CentroCosto crearVinculado(String nombre, String tipo, Integer grupoId, Integer eventoId) {
        String base = nombre == null || nombre.isBlank() ? tipo : nombre.trim();
        if (base.length() > 70) base = base.substring(0, 70);
        String candidato = base;
        if (centros.findByNombreIgnoreCase(candidato).isPresent()) {
            candidato = base + " (" + (grupoId != null ? "grupo " + grupoId : "evento " + eventoId) + ")";
        }
        CentroCosto c = new CentroCosto();
        c.setNombre(candidato);
        c.setTipo(tipo);
        c.setGrupoId(grupoId);
        c.setEventoId(eventoId);
        c.setActivo(Boolean.TRUE);
        c.setCreadoEn(LocalDateTime.now());
        return centros.saveAndFlush(c);
    }

    /**
     * Reparto en partes iguales entre los centros dados (foto fija de una factura). No exige que el centro siga activo:
     * es la foto de lo que era cierto el dia de la emision. Los porcentajes suman exactamente 100 y los valores el total.
     */
    @Transactional
    public Reparto repartirEnPartesIguales(String entidadTipo, Integer entidadId, BigDecimal total, List<Integer> centroIds) {
        List<DistribucionCosto> previas = distribuciones.findByEntidadTipoAndEntidadIdOrderByIdAsc(entidadTipo, entidadId);
        if (!previas.isEmpty()) {
            distribuciones.deleteAll(previas);
            distribuciones.flush();
        }
        List<Integer> unicos = centroIds == null ? List.of() : centroIds.stream().distinct().toList();
        if (unicos.isEmpty() || total == null || total.signum() <= 0) return obtener(entidadTipo, entidadId, total);
        BigDecimal parte = CIEN.divide(BigDecimal.valueOf(unicos.size()), 4, RoundingMode.DOWN);
        BigDecimal resto = CIEN.subtract(parte.multiply(BigDecimal.valueOf(unicos.size())));
        List<DistribucionCosto> nuevas = new ArrayList<>();
        for (int i = 0; i < unicos.size(); i++) {
            nuevas.add(linea(entidadTipo, entidadId, unicos.get(i), i == 0 ? parte.add(resto) : parte, null));
        }
        asignarValores(nuevas, total);
        nuevas.forEach(distribuciones::save);
        distribuciones.flush();
        return obtener(entidadTipo, entidadId, total);
    }
}
