package com.varcal.cheermanager.Service.Clubes;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** Bitacora de cambios de tarifas, limites, paquetes y funciones (V71). Tabla de plataforma: SQL directo. */
@Service
public class HistorialTarifasService {

    public record Entrada(Long id, java.time.LocalDateTime fecha, String usuario, String tipo, Integer referenciaId,
            String referencia, String campo, String valorAnterior, String valorNuevo, String alcance, String nota) {
    }

    private final JdbcTemplate jdbc;

    public HistorialTarifasService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** tipo: PLAN | PAQUETE | CLUB | FUNCION. */
    public void registrar(String tipo, Integer referenciaId, String referencia, String campo, Object anterior,
            Object nuevo, String alcance, String nota) {
        jdbc.update("INSERT INTO historial_tarifas (usuario, tipo, referencia_id, referencia, campo, valor_anterior, "
                + "valor_nuevo, alcance, nota) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", usuario(), tipo, referenciaId,
                recortar(referencia, 120), campo, recortar(texto(anterior), 200), recortar(texto(nuevo), 200),
                alcance, recortar(nota, 300));
    }

    public List<Entrada> listar(int limite) {
        int tope = Math.max(1, Math.min(limite, 500));
        return jdbc.query("SELECT id, fecha, usuario, tipo, referencia_id, referencia, campo, valor_anterior, "
                + "valor_nuevo, alcance, nota FROM historial_tarifas ORDER BY fecha DESC, id DESC LIMIT ?",
                (rs, n) -> new Entrada(rs.getLong("id"), ((Timestamp) rs.getTimestamp("fecha")).toLocalDateTime(),
                        rs.getString("usuario"), rs.getString("tipo"), (Integer) rs.getObject("referencia_id"),
                        rs.getString("referencia"), rs.getString("campo"), rs.getString("valor_anterior"),
                        rs.getString("valor_nuevo"), rs.getString("alcance"), rs.getString("nota")),
                tope);
    }

    private static String usuario() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a == null ? null : recortar(a.getName(), 80);
    }

    private static String texto(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof java.math.BigDecimal b) {
            return b.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(o);
    }

    private static String recortar(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
