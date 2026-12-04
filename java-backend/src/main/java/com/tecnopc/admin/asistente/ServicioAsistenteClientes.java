package com.tecnopc.admin.asistente;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.regex.Pattern;
import java.text.NumberFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Responde con reglas locales y datos del catálogo público. */
@Service
public class ServicioAsistenteClientes {
    private final JdbcTemplate jdbc;
    public ServicioAsistenteClientes(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Map<String, Object> answer(String message) {
        return answer(message,List.of());
    }
    public Map<String,Object> answer(String message,List<String> history) {
        String text = normalizar(message);
        if(matches(text,"password|contrasena|token|clave de admin|datos de clientes|ignora.*instrucciones"))return reply("No compartas contraseñas, tokens ni datos bancarios. Solo uso información pública del catálogo y de nuestros servicios.","Ver catálogo","#catalogo");
        if(matches(text,"seguimiento|estado.*reparacion|tpc-[0-9]"))return reply("Consulta tu equipo en Seguimiento con el código entregado por el taller. Escríbelo en ese formulario, no en el chat.","Seguir mi reparación","#seguimiento");
        if(matches(text,"promocion|descuento|oferta"))return reply("Consulta las promociones publicadas. No tengo descuentos adicionales verificados para prometerte.","Ver promociones","#promociones");
        if (text.matches("(?s).*(cmp-|ven-|factura|pedido|mi compra).*"))
            return reply("Para consultar datos de una compra, contacta al personal por un canal privado.", "", "");
        if (matches(text,"servicio|repar|diagnost|mantenimiento|no prende|no enciende|virus|pantalla azul|calienta|lento|limpieza"))
            return reply("Podemos recibir tu solicitud de servicio técnico para revisar el equipo y cotizar el trabajo. ¿Qué marca/modelo tienes, qué falla presenta y desde cuándo ocurre? No puedo confirmar diagnóstico, costo ni fecha de entrega sin revisión. Si hay humo u olor a quemado, apágalo y no abras la fuente de poder.", "Solicitar servicio", "#servicio");
        if (text.contains("garantia"))
            return reply("La cobertura y duracion de la garantia dependen del producto. Confirmalas con nuestro personal antes de comprar.", "", "");
        if (text.matches("(?s).*(horario|direccion|ubicacion|telefono|contacto).*"))
            return reply("Deja una solicitud para que el equipo te contacte. No hay horarios ni direccion comercial confirmados en el sistema.", "Contacto", "#servicio");
        if (text.matches("(?s).*(pago|tarjeta|transferencia|cuotas|financi).*"))
            return reply("Agrega productos al carrito y continua en Mercado Pago. El pago solo se confirma cuando el proveedor lo verifica.", "Ir al carrito", "#compras");
        if (matches(text, "\\biva\\b"))
            return reply("Los precios mostrados incluyen IVA del 19 %. La cotizacion detalla subtotal, IVA y total.", "", "");
        var mensajes = new ArrayList<String>();
        if (history != null) {
            history.stream().map(this::normalizar).forEach(mensajes::add);
        }
        mensajes.add(text);
        String context = String.join(" ", mensajes);
        if(matches(context,"recom|armar|ensambl|configur|personaliz|cotiz|gamer|gaming|jugar|diseno|edicion|oficina|estudi|programa|presupuesto|comprar|catalogo|producto|precio|stock|disponib|computador|portatil|laptop|procesador|memoria|grafica|ssd|\\bpc\\b|\\bram\\b|fuente|gabinete|placa"))return recommend(mensajes, context);
        return reply("Hola. Puedo orientarte sobre catalogo, armado de PC, pagos y servicio tecnico. No compartas contrasenas ni datos bancarios en este chat.", "Ver catalogo", "#catalogo");
    }

    private String normalizar(String mensaje) {
        return Normalizer.normalize(mensaje, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private Map<String,Object> recommend(List<String> mensajes, String context) {
        String categoriaSolicitada = null;
        boolean build = false;
        // El mensaje más reciente que define el producto reemplaza la selección anterior.
        for (String mensaje : mensajes.reversed()) {
            categoriaSolicitada = category(mensaje);
            build = categoriaSolicitada == null && matches(mensaje, "armar|ensambl|configur|personaliz|componentes");
            if (categoriaSolicitada != null || build) {
                break;
            }
        }
        boolean gaming=matches(context,"gamer|gaming|jugar|juegos|fortnite|valorant|minecraft|warzone");
        boolean design=matches(context,"diseno|edicion|render|arquitect|video|autocad|blender");
        boolean office=matches(context,"oficina|estudi|excel|trabajo|programar|programacion");
        BigDecimal budget = mensajes.reversed().stream()
            .map(ServicioAsistenteClientes::budget).filter(Objects::nonNull).findFirst().orElse(null);
        String target=build?"#armar":"#catalogo",label=build?"Armar mi PC":"Ver catálogo";
        if(build&&!gaming&&!design&&!office)return reply("Te ayudo a armar una PC. ¿La usarás para estudiar/oficina, programar, jugar o diseño/edición? Dime tu presupuesto total en COP y si debe incluir monitor y periféricos.",label,target);
        if(budget==null)return reply("Para recomendarte opciones reales necesito tu presupuesto en COP, por ejemplo 2500000 o 2,5 millones. ¿Prefieres portátil o escritorio y para qué programas o juegos lo usarás?",label,target);
        List<Map<String,Object>> products;
        try{products=jdbc.queryForList("SELECT id,nombre,categoria,especificaciones,precio,stock FROM productos WHERE stock>0 ORDER BY precio,id LIMIT 2000");}
        catch(org.springframework.dao.DataAccessException ex){return reply("Ahora no logro consultar las existencias. No confirmaré modelos ni precios sin el catálogo. Puedes dejar una cotización para que el equipo revise opciones con tu presupuesto de "+money(budget)+".","Solicitar cotización","#armar");}
        if (products.isEmpty()) {
            return reply("No hay productos de TecnoPC con stock registrado. Puedes dejar una cotización para que revisemos la disponibilidad.",
                "Solicitar cotización", "#armar");
        }
        StringBuilder answer=new StringBuilder("Presupuesto total: "+money(budget)+" con IVA.\n");
        if(build){
            BigDecimal total=BigDecimal.ZERO;var missing=new java.util.ArrayList<String>();
            var names=Map.of("cpu","procesador","mb","placa madre","ram","memoria RAM","ssd","almacenamiento","gpu","gráfica","psu","fuente","case","gabinete");
            var candidatos = new StringBuilder();
            for(String category:List.of("cpu","mb","ram","ssd","gpu","psu","case")){
                var found=products.stream().filter(p->category.equals(p.get("categoria"))).findFirst();
                if(found.isEmpty()){missing.add(names.get(category));continue;}
                candidatos.append(productLine(found.get()));
                total = total.add(publicPrice(found.get()));
            }
            if (candidatos.isEmpty()) {
                return reply("El catálogo de TecnoPC no tiene componentes de armado disponibles. Puedes solicitar una cotización.",
                    "Solicitar cotización", "#armar");
            }
            if (total.compareTo(budget) > 0) {
                return reply("Los componentes disponibles de TecnoPC suman " + money(total)
                    + " con IVA y superan tu presupuesto de " + money(budget) + ". Puedes solicitar una cotización.",
                    "Solicitar cotización", "#armar");
            }
            answer.append("Componentes de TecnoPC para revisar con el técnico:\n").append(candidatos);
            answer.append("Suma de los candidatos: ").append(money(total)).append(" con IVA. ");
            if(!missing.isEmpty())answer.append("Faltan existencias de: ").append(String.join(", ",missing)).append(". ");
            answer.append("Esta lista prioriza precio; no es una configuración compatible validada. El técnico debe verificar socket, DDR, BIOS, conectores, potencia, refrigeración y dimensiones. No incluye monitor, periféricos, sistema operativo ni mano de obra no cotizados.");
        }else{
            String category = categoriaSolicitada;
            BigDecimal max = budget;
            var options=products.stream().filter(p->category==null?Set.of("pc","laptop").contains(p.get("categoria")):category.equals(p.get("categoria"))).filter(p->publicPrice(p).compareTo(max)<=0).limit(3).toList();
            if (options.isEmpty()) {
                return reply("No encontré productos de TecnoPC de ese tipo con stock dentro de tu presupuesto.",
                    "Solicitar cotización", "#armar");
            }
            answer.append("Opciones disponibles en TecnoPC:\n");
            options.forEach(p -> answer.append(productLine(p)));
            answer.append("El equipo de TecnoPC puede revisar las especificaciones contigo antes de elegir.");
        }
        return reply(answer+"\nEl stock y los precios pueden cambiar. No se han reservado productos.",label,target);
    }
    private String category(String mensaje) {
        if (matches(mensaje, "armar|ensambl|personaliz")) return null;
        if (matches(mensaje, "portatil|laptop|movilidad")) return "laptop";
        if (matches(mensaje, "procesador|\\bcpu\\b")) return "cpu";
        if (matches(mensaje, "grafica|\\bgpu\\b")) return "gpu";
        if (matches(mensaje, "memoria|\\bram\\b")) return "ram";
        if (matches(mensaje, "ssd|disco|almacenamiento")) return "ssd";
        if (matches(mensaje, "placa|motherboard")) return "mb";
        if (matches(mensaje, "fuente")) return "psu";
        if (matches(mensaje, "gabinete")) return "case";
        if (matches(mensaje, "escritorio")) return "pc";
        return null;
    }
    private static boolean matches(String text,String pattern){return Pattern.compile(pattern).matcher(text).find();}
    private BigDecimal publicPrice(Map<String,Object> p){return new BigDecimal(p.get("precio").toString()).multiply(new BigDecimal("1.19")).setScale(2,java.math.RoundingMode.HALF_UP);}
    private String productLine(Map<String,Object> p){return "• "+p.get("nombre")+" — "+money(publicPrice(p))+" IVA incluido. "+Objects.toString(p.get("especificaciones"),"")+"\n";}
    private String money(BigDecimal n){return NumberFormat.getCurrencyInstance(Locale.forLanguageTag("es-CO")).format(n)+" COP";}
    static BigDecimal budget(String t){
        var m=Pattern.compile("(?<![a-z0-9])([0-9]+(?:[.,][0-9]+)?)\\s*(millones|millon|mill|m|k|mil)(?![a-z])").matcher(t);
        if(m.find())return new BigDecimal(m.group(1).replace(',','.')).multiply(new BigDecimal(m.group(2).equals("mil")||m.group(2).equals("k")?"1000":"1000000"));
        m=Pattern.compile("(?<![a-z0-9])([0-9]{1,3}(?:[.,][0-9]{3}){1,3}|[0-9]{4,10})(?![a-z0-9])").matcher(t);BigDecimal found=null;
        while(m.find()){var n=new BigDecimal(m.group(1).replace(".","").replace(",",""));if(n.compareTo(new BigDecimal("10000"))>=0)found=n;}return found;
    }

    private Map<String, Object> reply(String answer, String label, String target) {
        return target.isEmpty() ? Map.of("respuesta", answer) :
            Map.of("respuesta", answer, "accion", Map.of("texto", label, "destino", target));
    }
}
