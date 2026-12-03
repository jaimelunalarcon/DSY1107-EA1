package cl.duoc.dsy1107.ae1.presupuestos;

import cl.duoc.dsy1107.ae1.fx.CotizacionCliente;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
public class SolicitudPresupuestoService {

    private static final Sort ORDEN = Sort.by(Sort.Direction.DESC, "creadoEn");

    private final SolicitudPresupuestoRepository repositorio;
    private final Clock reloj;
    private final ApplicationEventPublisher eventos;
    private final CotizacionCliente cotizaciones;

    public SolicitudPresupuestoService(
            SolicitudPresupuestoRepository repositorio,
            Clock reloj,
            ApplicationEventPublisher eventos,
            CotizacionCliente cotizaciones) {
        this.repositorio = repositorio;
        this.reloj = reloj;
        this.eventos = eventos;
        this.cotizaciones = cotizaciones;
    }

    @Transactional(readOnly = true)
    public List<SolicitudPresupuesto> listar() {
        return repositorio.findAll(ORDEN);
    }

    @Transactional(readOnly = true)
    public SolicitudPresupuesto obtener(long id) {
        return repositorio.findById(id)
                .orElseThrow(() -> new SolicitudNoEncontradaException(id));
    }

    @Transactional
    public SolicitudPresupuesto crear(
            String titulo,
            String descripcion,
            int monto,
            MonedaSolicitud moneda,
            LocalDate fechaCompra,
            String solicitante,
            CategoriaSolicitud categoria) {
        MonedaSolicitud mon = moneda == null ? MonedaSolicitud.CLP : moneda;
        LocalDate fecha = fechaCompra == null ? LocalDate.now(reloj) : fechaCompra;
        SolicitudPresupuesto creada = repositorio.save(
                new SolicitudPresupuesto(
                        titulo, descripcion, monto, mon, fecha, solicitante, categoria, reloj.instant()));
        eventos.publishEvent(SolicitudEvento.de(SolicitudEvento.Tipo.CREADA, creada, creada.getCreadoEn()));
        return creada;
    }

    /** Solo mientras esta PENDIENTE (CRUD del trabajador). */
    @Transactional
    public SolicitudPresupuesto actualizar(
            long id,
            String titulo,
            String descripcion,
            int monto,
            MonedaSolicitud moneda,
            LocalDate fechaCompra,
            CategoriaSolicitud categoria) {
        SolicitudPresupuesto s = obtener(id);
        exigirPendiente(s, "editar");
        MonedaSolicitud mon = moneda == null ? MonedaSolicitud.CLP : moneda;
        LocalDate fecha = fechaCompra == null ? s.getFechaCompra() : fechaCompra;
        s.actualizarPendiente(titulo, descripcion, monto, mon, fecha, categoria);
        return s;
    }

    /** Solo mientras esta PENDIENTE. */
    @Transactional
    public void eliminar(long id) {
        SolicitudPresupuesto s = obtener(id);
        exigirPendiente(s, "eliminar");
        repositorio.delete(s);
    }

    /**
     * Solo PENDIENTE puede pasar a APROBADA o RECHAZADA. La autorizacion de
     * "quien puede decidir" la hace el API Gateway (scope presupuestos/decidir).
     * Si la moneda no es CLP, intenta liquidar con la cotización de fecha_compra
     * (stream Kafka / fx-ms) antes de emitir el evento.
     */
    @Transactional
    public SolicitudPresupuesto decidir(long id, EstadoSolicitud nuevoEstado, String comentario) {
        if (nuevoEstado != EstadoSolicitud.APROBADA && nuevoEstado != EstadoSolicitud.RECHAZADA) {
            throw new DecisionInvalidaException("La decision debe ser APROBADA o RECHAZADA");
        }
        SolicitudPresupuesto s = obtener(id);
        exigirPendiente(s, "decidir");
        if (nuevoEstado == EstadoSolicitud.APROBADA) {
            liquidarSiCorresponde(s);
        }
        s.decidir(nuevoEstado, comentario, reloj.instant());
        eventos.publishEvent(SolicitudEvento.de(SolicitudEvento.Tipo.DECIDIDA, s, s.getDecididoEn()));
        return s;
    }

    /**
     * Calcula monto_clp con la cotización de la fecha de compra (fx-ms / Kafka).
     * Idempotente si ya está liquidada en CLP.
     */
    @Transactional
    public SolicitudPresupuesto liquidar(long id) {
        SolicitudPresupuesto s = obtener(id);
        liquidarSiCorresponde(s);
        return s;
    }

    private void liquidarSiCorresponde(SolicitudPresupuesto s) {
        if (s.getMoneda() == MonedaSolicitud.CLP) {
            s.liquidarEnClp(s.getMonto());
            return;
        }
        if (s.getMontoClp() != null) {
            return;
        }
        double tasa = cotizaciones.tasaClp(s.getMoneda(), s.getFechaCompra());
        int clp = (int) Math.round(s.getMonto() * tasa);
        if (clp <= 0) {
            throw new DecisionInvalidaException(
                    "No se pudo liquidar la solicitud " + s.getId()
                            + ": cotización inválida para " + s.getMoneda()
                            + " en " + s.getFechaCompra());
        }
        s.liquidarEnClp(clp);
    }

    private static void exigirPendiente(SolicitudPresupuesto s, String accion) {
        if (s.getEstado() != EstadoSolicitud.PENDIENTE) {
            throw new DecisionInvalidaException(
                    "No se puede " + accion + " la solicitud " + s.getId()
                            + ": esta " + s.getEstado());
        }
    }
}
