package cl.duoc.dsy1107.fx.servicio;

import cl.duoc.dsy1107.fx.config.FxProperties;
import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Dominio del monitor FX: variación porcentual y alertas (independiente de Kafka).
 */
@Service
public class MonitorFxService {

    private static final Logger log = LoggerFactory.getLogger(MonitorFxService.class);

    private final FxProperties props;
    private final ConcurrentHashMap<MonedaFx, Double> ultimas = new ConcurrentHashMap<>();

    public MonitorFxService(FxProperties props) {
        this.props = props;
    }

    public ResultadoMonitor evaluar(CotizacionMensaje msg) {
        Double previa = ultimas.get(msg.moneda());
        ResultadoMonitor resultado;
        if (previa != null && previa > 0) {
            double cambio = Math.abs((msg.tasaClp() - previa) / previa) * 100.0;
            if (cambio >= props.umbralAlertaPorcentaje()) {
                log.warn("ALERTA FX {} varió {}% ({} → {})", msg.moneda(),
                        String.format("%.2f", cambio), previa, msg.tasaClp());
                resultado = new ResultadoMonitor(Tipo.ALERTA, previa, msg.tasaClp(), cambio);
            } else {
                log.info("Monitor {} estable (Δ={}%)", msg.moneda(), String.format("%.2f", cambio));
                resultado = new ResultadoMonitor(Tipo.ESTABLE, previa, msg.tasaClp(), cambio);
            }
        } else {
            log.info("Monitor {} primera lectura: {}", msg.moneda(), msg.tasaClp());
            resultado = new ResultadoMonitor(Tipo.PRIMERA_LECTURA, null, msg.tasaClp(), null);
        }
        ultimas.put(msg.moneda(), msg.tasaClp());
        return resultado;
    }

    public enum Tipo {
        PRIMERA_LECTURA,
        ESTABLE,
        ALERTA
    }

    public record ResultadoMonitor(Tipo tipo, Double previa, double actual, Double variacionPct) {
    }
}
