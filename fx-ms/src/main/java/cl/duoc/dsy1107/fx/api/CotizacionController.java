package cl.duoc.dsy1107.fx.api;

import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;
import cl.duoc.dsy1107.fx.servicio.CotizacionProductor;
import cl.duoc.dsy1107.fx.servicio.CotizacionStore;
import cl.duoc.dsy1107.fx.servicio.FrankfurterCliente;
import cl.duoc.dsy1107.fx.config.FxProperties;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/cotizaciones")
public class CotizacionController {

    private final CotizacionStore store;
    private final FrankfurterCliente frankfurter;
    private final CotizacionProductor productor;
    private final FxProperties props;

    public CotizacionController(
            CotizacionStore store,
            FrankfurterCliente frankfurter,
            CotizacionProductor productor,
            FxProperties props) {
        this.store = store;
        this.frankfurter = frankfurter;
        this.productor = productor;
        this.props = props;
    }

    /** Cotización para liquidar viáticos: store Kafka o Frankfurter on-demand. */
    @GetMapping("/{moneda}")
    public ResponseEntity<CotizacionMensaje> obtener(
            @PathVariable MonedaFx moneda,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now();
        return store.porFecha(moneda, dia)
                .or(() -> {
                    double tasa = frankfurter.tasaClp(moneda, dia);
                    return java.util.Optional.of(new CotizacionMensaje(
                            moneda, tasa, dia, "frankfurter-directo", Instant.now()));
                })
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/publicar")
    public Map<String, Object> forzarPublicacion(
            @RequestParam(defaultValue = "USD") MonedaFx moneda,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now();
        String topic = moneda == MonedaFx.USD ? props.topics().usd() : props.topics().eur();
        productor.publicar(moneda, dia, topic);
        return Map.of("ok", true, "moneda", moneda.name(), "fecha", dia.toString(), "topic", topic);
    }
}
