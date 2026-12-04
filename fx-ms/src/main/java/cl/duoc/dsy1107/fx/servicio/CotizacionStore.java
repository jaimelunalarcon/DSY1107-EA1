package cl.duoc.dsy1107.fx.servicio;

import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Historial en memoria alimentado por {@code fx-historial}.
 * Tras reinicio el listener hace {@code seekToBeginning} y vuelve a cargar desde la retención Kafka.
 */
@Component
public class CotizacionStore {

    private final Map<String, CotizacionMensaje> porClave = new ConcurrentHashMap<>();
    private final Map<MonedaFx, CotizacionMensaje> ultima = new ConcurrentHashMap<>();

    public void limpiar() {
        porClave.clear();
        ultima.clear();
    }

    public void guardar(CotizacionMensaje c) {
        porClave.put(clave(c.moneda(), c.fecha()), c);
        ultima.merge(c.moneda(), c, (a, b) -> a.publicadoEn().isAfter(b.publicadoEn()) ? a : b);
    }

    public Optional<CotizacionMensaje> porFecha(MonedaFx moneda, LocalDate fecha) {
        CotizacionMensaje exacta = porClave.get(clave(moneda, fecha));
        if (exacta != null) {
            return Optional.of(exacta);
        }
        return porClave.values().stream()
                .filter(c -> c.moneda() == moneda && !c.fecha().isAfter(fecha))
                .max(Comparator.comparing(CotizacionMensaje::fecha));
    }

    public Optional<CotizacionMensaje> ultima(MonedaFx moneda) {
        return Optional.ofNullable(ultima.get(moneda));
    }

    private static String clave(MonedaFx moneda, LocalDate fecha) {
        return moneda.name() + "|" + fecha;
    }
}
