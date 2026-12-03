package cl.duoc.dsy1107.fx.kafka;

import cl.duoc.dsy1107.fx.config.FxProperties;
import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;
import cl.duoc.dsy1107.fx.servicio.CotizacionStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Dos consumer groups sobre los mismos tópicos:
 * - fx-monitor: alertas de variación
 * - fx-historial: alimenta store para liquidaciones
 */
@Component
public class CotizacionConsumidores {

    private static final Logger log = LoggerFactory.getLogger(CotizacionConsumidores.class);

    private final CotizacionStore store;
    private final FxProperties props;
    private volatile Double ultimaUsd;
    private volatile Double ultimaEur;

    public CotizacionConsumidores(CotizacionStore store, FxProperties props) {
        this.store = store;
        this.props = props;
    }

    @KafkaListener(
            topics = {"${fx.topics.usd}", "${fx.topics.eur}"},
            groupId = "fx-monitor")
    public void monitorear(@Payload CotizacionMensaje msg) {
        validar(msg);
        Double previa = msg.moneda() == MonedaFx.USD ? ultimaUsd : ultimaEur;
        if (previa != null && previa > 0) {
            double cambio = Math.abs((msg.tasaClp() - previa) / previa) * 100.0;
            if (cambio >= props.umbralAlertaPorcentaje()) {
                log.warn("ALERTA FX {} varió {}% ({} → {})", msg.moneda(),
                        String.format("%.2f", cambio), previa, msg.tasaClp());
            } else {
                log.info("Monitor {} estable (Δ={}%)", msg.moneda(), String.format("%.2f", cambio));
            }
        } else {
            log.info("Monitor {} primera lectura: {}", msg.moneda(), msg.tasaClp());
        }
        if (msg.moneda() == MonedaFx.USD) {
            ultimaUsd = msg.tasaClp();
        } else {
            ultimaEur = msg.tasaClp();
        }
    }

    @KafkaListener(
            topics = {"${fx.topics.usd}", "${fx.topics.eur}"},
            groupId = "fx-historial")
    public void historial(@Payload CotizacionMensaje msg) {
        validar(msg);
        store.guardar(msg);
        log.debug("Historial {} fecha={} tasa={}", msg.moneda(), msg.fecha(), msg.tasaClp());
    }

    private static void validar(CotizacionMensaje msg) {
        if (msg == null || msg.moneda() == null || msg.fecha() == null) {
            throw new IllegalArgumentException("CotizacionMensaje incompleto");
        }
        if (msg.tasaClp() <= 0) {
            throw new IllegalArgumentException("tasaClp debe ser positiva: " + msg.tasaClp());
        }
    }
}
