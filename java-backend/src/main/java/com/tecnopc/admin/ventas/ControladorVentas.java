package com.tecnopc.admin.ventas;

import com.tecnopc.admin.ventas.ServicioRegistroVentas.Venta;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/vendedor")
public class ControladorVentas {
    private final JdbcTemplate jdbc;
    private final ServicioRegistroVentas registroVentas;

    public ControladorVentas(JdbcTemplate jdbc, ServicioRegistroVentas registroVentas) {
        this.jdbc = jdbc;
        this.registroVentas = registroVentas;
    }

    @GetMapping("/productos")
    public List<Map<String, Object>> productos() {
        return jdbc.queryForList("SELECT id,nombre,categoria,stock,precio FROM productos ORDER BY nombre LIMIT 500");
    }

    @GetMapping("/mis-ventas")
    public List<Map<String, Object>> misVentas(Authentication auth) {
        return jdbc.queryForList("SELECT numero,cliente_nombre,total,estado,creado_en FROM compras WHERE vendedor_usuario=? ORDER BY id DESC LIMIT 100", auth.getName());
    }

    @GetMapping("/ventas/{numero}/recibo")
    public ResponseEntity<?> recibo(@PathVariable String numero, Authentication auth) {
        if (numero.length() > 64) {
            return ResponseEntity.badRequest().body(Map.of("mensaje", "Número de venta inválido"));
        }
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        var rows = jdbc.queryForList("SELECT id,numero,cliente_nombre,cliente_documento,subtotal,iva,total,estado,creado_en,vendedor_usuario FROM compras WHERE numero=? AND (vendedor_usuario=? OR ?)", numero, auth.getName(), admin);
        if (rows.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("mensaje", "Venta no encontrada o sin permiso para consultar su recibo"));
        }
        var sale = rows.getFirst();
        var items = jdbc.queryForList("SELECT nombre_producto,cantidad,precio_unitario,subtotal FROM compra_detalles WHERE compra_id=? ORDER BY id", sale.get("id"));
        return ResponseEntity.ok(Map.of("venta", receiptFields(sale), "items", items.stream().map(this::receiptFields).toList()));
    }
    private Map<String, Object> receiptFields(Map<String, Object> row) {
        var result = new LinkedHashMap<String, Object>();
        row.forEach((key, value) -> result.put(key.toLowerCase(Locale.ROOT), value));
        return result;
    }

    @PostMapping({"/ventas", "/v2/ventas"})
    public ResponseEntity<?> venta(@Valid @RequestBody Venta venta, Authentication auth,
                                   @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return registroVentas.registrar(venta, auth.getName(), key);
    }
}
