package cl.duoc.dsy1107.kadmin.servicio;

import cl.duoc.dsy1107.kadmin.dto.GrupoDetalle;
import cl.duoc.dsy1107.kadmin.dto.GrupoResumen;
import cl.duoc.dsy1107.kadmin.dto.MiembroGrupo;
import cl.duoc.dsy1107.kadmin.dto.OffsetLagVista;
import cl.duoc.dsy1107.kadmin.dto.OffsetParticion;
import cl.duoc.dsy1107.kadmin.dto.ResetOffsetsRequest;
import cl.duoc.dsy1107.kadmin.error.RecursoNoEncontradoException;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.ConsumerGroupListing;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsResult;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.MemberDescription;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

@Service
public class GrupoAdminService {

    private final KafkaAdmin kafkaAdmin;

    public GrupoAdminService(KafkaAdmin kafkaAdmin) {
        this.kafkaAdmin = kafkaAdmin;
    }

    public List<GrupoResumen> listar() {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            List<ConsumerGroupListing> listings = new ArrayList<>(
                    client.listConsumerGroups().all().get());
            if (listings.isEmpty()) {
                return List.of();
            }
            List<String> ids = listings.stream().map(ConsumerGroupListing::groupId).toList();
            Map<String, ConsumerGroupDescription> desc =
                    client.describeConsumerGroups(ids).all().get();
            return listings.stream()
                    .sorted((a, b) -> a.groupId().compareTo(b.groupId()))
                    .map(l -> {
                        ConsumerGroupDescription d = desc.get(l.groupId());
                        String state = d != null && d.state() != null ? d.state().toString() : "UNKNOWN";
                        return new GrupoResumen(l.groupId(), l.isSimpleConsumerGroup(), state);
                    })
                    .toList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al listar grupos", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Error al listar grupos: " + causa(e), e);
        }
    }

    public GrupoDetalle obtener(String groupId) {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            ConsumerGroupDescription desc;
            try {
                desc = client.describeConsumerGroups(List.of(groupId)).all().get().get(groupId);
            } catch (ExecutionException e) {
                if (e.getCause() instanceof GroupIdNotFoundException) {
                    throw new RecursoNoEncontradoException("Grupo no encontrado: " + groupId);
                }
                throw e;
            }
            if (desc == null) {
                throw new RecursoNoEncontradoException("Grupo no encontrado: " + groupId);
            }

            List<MiembroGrupo> miembros = desc.members().stream()
                    .map(this::aMiembro)
                    .toList();

            ListConsumerGroupOffsetsResult offsetsResult = client.listConsumerGroupOffsets(groupId);
            Map<TopicPartition, OffsetAndMetadata> committed =
                    offsetsResult.partitionsToOffsetAndMetadata().get();

            List<OffsetLagVista> lags = List.of();
            long lagTotal = 0;
            if (committed != null && !committed.isEmpty()) {
                Map<TopicPartition, OffsetSpec> latestReq = committed.keySet().stream()
                        .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));
                Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends =
                        client.listOffsets(latestReq).all().get();

                List<OffsetLagVista> tmp = new ArrayList<>();
                for (Map.Entry<TopicPartition, OffsetAndMetadata> e : committed.entrySet()) {
                    TopicPartition tp = e.getKey();
                    long committedOff = e.getValue() != null ? e.getValue().offset() : 0L;
                    ListOffsetsResult.ListOffsetsResultInfo endInfo = ends.get(tp);
                    long end = endInfo != null ? endInfo.offset() : committedOff;
                    long lag = Math.max(0L, end - committedOff);
                    lagTotal += lag;
                    tmp.add(new OffsetLagVista(tp.topic(), tp.partition(), committedOff, end, lag));
                }
                tmp.sort((a, b) -> {
                    int c = a.topic().compareTo(b.topic());
                    return c != 0 ? c : Integer.compare(a.partition(), b.partition());
                });
                lags = tmp;
            }

            String assignor = desc.partitionAssignor() != null ? desc.partitionAssignor() : "";
            return new GrupoDetalle(
                    groupId,
                    desc.state() != null ? desc.state().toString() : "UNKNOWN",
                    assignor,
                    miembros,
                    lags,
                    lagTotal);
        } catch (RecursoNoEncontradoException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al describir grupo", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof GroupIdNotFoundException) {
                throw new RecursoNoEncontradoException("Grupo no encontrado: " + groupId);
            }
            throw new IllegalStateException("Error al describir grupo: " + causa(e), e);
        }
    }

    public void eliminar(String groupId) {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            client.deleteConsumerGroups(List.of(groupId)).all().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al eliminar grupo", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof GroupIdNotFoundException) {
                throw new RecursoNoEncontradoException("Grupo no encontrado: " + groupId);
            }
            throw new IllegalStateException("No se pudo eliminar grupo: " + causa(e), e);
        }
    }

    /** alterConsumerGroupOffsets — el grupo no debe tener consumidores activos. */
    public Map<String, Long> resetOffsets(String groupId, ResetOffsetsRequest req) {
        Map<TopicPartition, OffsetAndMetadata> offsets = new HashMap<>();
        for (OffsetParticion o : req.offsets()) {
            offsets.put(
                    new TopicPartition(o.topic(), o.partition()),
                    new OffsetAndMetadata(o.offset()));
        }
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            try {
                client.describeConsumerGroups(List.of(groupId)).all().get();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof GroupIdNotFoundException) {
                    throw new RecursoNoEncontradoException("Grupo no encontrado: " + groupId);
                }
                throw e;
            }
            client.alterConsumerGroupOffsets(groupId, offsets).all().get();
            return offsets.entrySet().stream()
                    .collect(Collectors.toMap(
                            e -> e.getKey().topic() + "-" + e.getKey().partition(),
                            e -> e.getValue().offset()));
        } catch (RecursoNoEncontradoException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al resetear offsets", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("No se pudo resetear offsets: " + causa(e), e);
        }
    }

    private MiembroGrupo aMiembro(MemberDescription m) {
        List<String> assignment = m.assignment().topicPartitions().stream()
                .map(tp -> tp.topic() + "-" + tp.partition())
                .sorted()
                .toList();
        return new MiembroGrupo(m.consumerId(), m.clientId(), m.host(), assignment);
    }

    private static String causa(ExecutionException e) {
        return e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
    }
}
