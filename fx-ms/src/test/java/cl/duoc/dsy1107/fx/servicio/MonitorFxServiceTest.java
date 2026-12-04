package cl.duoc.dsy1107.fx.servicio;

import cl.duoc.dsy1107.fx.config.FxProperties;
import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;
import cl.duoc.dsy1107.fx.servicio.MonitorFxService.ResultadoMonitor;
import cl.duoc.dsy1107.fx.servicio.MonitorFxService.Tipo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MonitorFxServiceTest {

    private MonitorFxService monitor;

    @BeforeEach
    void setUp() {
        FxProperties props = new FxProperties(null, null, null, (short) 0, null, 2.0);
        monitor = new MonitorFxService(props);
    }

    @Test
    void primeraLectura() {
        ResultadoMonitor r = monitor.evaluar(msg(MonedaFx.USD, 950.0));
        assertEquals(Tipo.PRIMERA_LECTURA, r.tipo());
        assertNull(r.previa());
        assertEquals(950.0, r.actual());
        assertNull(r.variacionPct());
    }

    @Test
    void estableBajoUmbral() {
        monitor.evaluar(msg(MonedaFx.USD, 950.0));
        ResultadoMonitor r = monitor.evaluar(msg(MonedaFx.USD, 955.0));
        assertEquals(Tipo.ESTABLE, r.tipo());
        assertEquals(950.0, r.previa());
        assertEquals(955.0, r.actual());
    }

    @Test
    void alertaSobreUmbral() {
        monitor.evaluar(msg(MonedaFx.USD, 950.0));
        ResultadoMonitor r = monitor.evaluar(msg(MonedaFx.USD, 1000.0));
        assertEquals(Tipo.ALERTA, r.tipo());
        assertEquals(950.0, r.previa());
        assertEquals(1000.0, r.actual());
    }

    @Test
    void usdYEurNoSeMezclan() {
        monitor.evaluar(msg(MonedaFx.USD, 950.0));
        ResultadoMonitor eur = monitor.evaluar(msg(MonedaFx.EUR, 1050.0));
        assertEquals(Tipo.PRIMERA_LECTURA, eur.tipo());

        ResultadoMonitor usd = monitor.evaluar(msg(MonedaFx.USD, 955.0));
        assertEquals(Tipo.ESTABLE, usd.tipo());
        assertEquals(950.0, usd.previa());
    }

    private static CotizacionMensaje msg(MonedaFx moneda, double tasa) {
        return new CotizacionMensaje(moneda, tasa, LocalDate.of(2026, 10, 20), "test", Instant.parse("2026-10-20T12:00:00Z"));
    }
}
