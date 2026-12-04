package cl.duoc.dsy1107.fx.kafka;

import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.servicio.MonitorFxService;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Consumer group fx-monitor: adapta Kafka al dominio ({@link MonitorFxService}).
 * El historial para liquidar está en {@link CotizacionHistorialConsumidor}.
 */
@Component
public class CotizacionConsumidores {

    private final MonitorFxService monitor;

    public CotizacionConsumidores(MonitorFxService monitor) {
        this.monitor = monitor;
    }

    @KafkaListener(
            topics = {"${fx.topics.usd}", "${fx.topics.eur}"},
            groupId = "fx-monitor")
    public void monitorear(@Payload CotizacionMensaje msg) {
        CotizacionValidacion.exigirValida(msg);
        monitor.evaluar(msg);
    }
}
