package com.tecnopc.admin.taller;

import com.tecnopc.admin.taller.ServicioOrdenesTaller.Actualizacion;
import com.tecnopc.admin.taller.ServicioOrdenesTaller.Recepcion;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tecnico")
public class ControladorTaller {
    private final JdbcTemplate jdbc;
    private final ServicioOrdenesTaller ordenesTaller;

    public ControladorTaller(JdbcTemplate jdbc, ServicioOrdenesTaller ordenesTaller) {
        this.jdbc = jdbc;
        this.ordenesTaller = ordenesTaller;
    }

    @GetMapping("/solicitudes")
    public List<Map<String, Object>> solicitudes() {
        return jdbc.queryForList("SELECT s.id,s.nombre,s.telefono,s.detalle,s.estado,s.creado_en FROM solicitudes s LEFT JOIN reparaciones r ON r.solicitud_id=s.id WHERE s.tipo='servicio' AND r.id IS NULL ORDER BY s.id DESC LIMIT 100");
    }

    @GetMapping("/reparaciones")
    public List<Map<String, Object>> reparaciones() {
        return jdbc.queryForList("SELECT r.id,r.codigo_ingreso,r.solicitud_id,r.equipo,r.marca_modelo,r.serie,r.accesorios,r.diagnostico,r.trabajo_realizado,r.presupuesto,r.autorizado,r.estado,r.tecnico_usuario,r.fecha_entrega,r.creado_en,s.nombre AS cliente,s.telefono FROM reparaciones r JOIN solicitudes s ON s.id=r.solicitud_id ORDER BY r.id DESC LIMIT 200");
    }

    @GetMapping("/reparaciones/{id}/eventos")
    public List<Map<String, Object>> eventos(@PathVariable long id) {
        return jdbc.queryForList("SELECT usuario,evento,detalle,creado_en FROM reparacion_eventos WHERE reparacion_id=? ORDER BY id", id);
    }

    @PostMapping("/reparaciones")
    public ResponseEntity<?> recibir(@RequestBody Recepcion recepcion, Authentication auth) {
        return ordenesTaller.recibir(recepcion, auth.getName());
    }

    @PatchMapping("/reparaciones/{id}")
    public ResponseEntity<?> actualizar(@PathVariable long id, @RequestBody Actualizacion actualizacion,
                                        Authentication auth) {
        return ordenesTaller.actualizar(id, actualizacion, auth.getName());
    }
}
