package cl.duoc.dsy1107.fx.kafka;

import cl.duoc.dsy1107.fx.config.FxProperties;
import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Consumer group fx-monitor: alertas de variación sobre el stream (offsets normales).
 * El historial para liquidar está en {@link CotizacionHistorialConsumidor}.
 */
@Component
public class CotizacionConsumidores {

    private static final Logger log = LoggerFactory.getLogger(CotizacionConsumidores.class);

    private final FxProperties props;
    private volatile Double ultimaUsd;
    private volatile Double ultimaEur;

    public CotizacionConsumidores(FxProperties props) {
        this.props = props;
    }

    @KafkaListener(
            topics = {"${fx.topics.usd}", "${fx.topics.eur}"},
            groupId = "fx-monitor")
    public void monitorear(@Payload CotizacionMensaje msg) {
        CotizacionValidacion.exigirValida(msg);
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
}
