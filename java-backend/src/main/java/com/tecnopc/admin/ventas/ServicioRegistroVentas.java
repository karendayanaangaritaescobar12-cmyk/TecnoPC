package com.tecnopc.admin.ventas;

import com.tecnopc.admin.NotificationContact;
import com.tecnopc.admin.avisos.ServicioAvisosClientes;
import com.tecnopc.admin.operaciones.ServicioIdempotencia;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ServicioRegistroVentas {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ServicioAvisosClientes notifications;
    private final ServicioIdempotencia idempotency;

    public ServicioRegistroVentas(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                  ServicioAvisosClientes notifications, ServicioIdempotencia idempotency) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.notifications = notifications;
        this.idempotency = idempotency;
    }

    public record Item(Long productoId, Integer cantidad) {}

    public record Venta(String clienteNombre, String clienteDocumento, List<Item> items,
                        @Valid NotificationContact contacto) {}

    public ResponseEntity<?> registrar(Venta venta, String vendedor, String key) {
        ServicioIdempotencia.key(key);
        if (venta == null || venta.clienteNombre() == null || venta.clienteNombre().isBlank() || venta.clienteNombre().length() > 80 || venta.items() == null || venta.items().isEmpty() || venta.items().size() > 50) {
            return ResponseEntity.badRequest().body(Map.of("mensaje", "Cliente o productos inválidos"));
        }
        var cantidades = new TreeMap<Long, Integer>();
        for (var item : venta.items()) {
            if (item == null || item.productoId() == null || item.productoId() < 1 || item.cantidad() == null || item.cantidad() < 1 || item.cantidad() > 1000) {
                return ResponseEntity.badRequest().body(Map.of("mensaje", "Producto o cantidad inválida"));
            }
            cantidades.merge(item.productoId(), item.cantidad(), Integer::sum);
            if (cantidades.get(item.productoId()) > 1000) {
                return ResponseEntity.badRequest().body(Map.of("mensaje", "Cantidad excede el máximo"));
            }
        }
        try {
            var result = idempotency.execute("venta", vendedor, key, venta, () -> transactions.execute(status -> {
                var lineas = new ArrayList<Map<String, Object>>();
                BigDecimal subtotal = BigDecimal.ZERO;
                for (var entry : cantidades.entrySet()) {
                    var rows = jdbc.queryForList("SELECT id,nombre,precio,stock FROM productos WHERE id=? FOR UPDATE", entry.getKey());
                    if (rows.isEmpty()) {
                        throw new IllegalArgumentException("Producto no encontrado: " + entry.getKey());
                    }
                    var p = rows.get(0);
                    int cantidad = entry.getValue();
                    if (((Number)p.get("stock")).intValue() < cantidad) {
                        throw new IllegalArgumentException("Stock insuficiente: " + p.get("nombre"));
                    }
                    BigDecimal precio = (BigDecimal)p.get("precio");
                    BigDecimal linea = precio.multiply(BigDecimal.valueOf(cantidad));
                    subtotal = subtotal.add(linea);
                    lineas.add(Map.of("id", entry.getKey(), "nombre", p.get("nombre"), "cantidad", cantidad, "precio", precio, "subtotal", linea));
                }
                BigDecimal iva = subtotal.multiply(new BigDecimal("0.19")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal total = subtotal.add(iva);
                String numero = "VEN-" + java.time.LocalDate.now().toString().replace("-", "") + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
                jdbc.update("INSERT INTO compras(numero,cliente_nombre,cliente_documento,subtotal,iva,total,vendedor_usuario) VALUES (?,?,?,?,?,?,?)", numero, venta.clienteNombre().trim(), venta.clienteDocumento(), subtotal, iva, total, vendedor);
                Long compraId = jdbc.queryForObject("SELECT id FROM compras WHERE numero=?", Long.class, numero);
                notifications.saveContact("compras", compraId, venta.contacto());
                for (var l : lineas) {
                    jdbc.update("INSERT INTO compra_detalles(compra_id,producto_id,nombre_producto,cantidad,precio_unitario,subtotal) VALUES (?,?,?,?,?,?)", compraId, l.get("id"), l.get("nombre"), l.get("cantidad"), l.get("precio"), l.get("subtotal"));
                    if (jdbc.update("UPDATE productos SET stock=stock-? WHERE id=? AND stock>=?", l.get("cantidad"), l.get("id"), l.get("cantidad")) != 1) {
                        throw new IllegalArgumentException("No se pudo descontar inventario");
                    }
                }
                notifications.queue("compra:" + compraId, venta.contacto(), "compra_registrada", numero);
                return Map.of("registrada", true, "numero", numero, "total", total, "compraId", compraId);
            }));
            return ResponseEntity.status(HttpStatus.CREATED).body(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("mensaje", e.getMessage()));
        }
    }
}
