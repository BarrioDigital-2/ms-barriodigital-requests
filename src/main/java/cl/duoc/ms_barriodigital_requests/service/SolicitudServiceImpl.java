package cl.duoc.ms_barriodigital_requests.service;

import cl.duoc.ms_barriodigital_requests.dto.EstadoUpdateDTO;
import cl.duoc.ms_barriodigital_requests.dto.SolicitudDTO;
import cl.duoc.ms_barriodigital_requests.dto.SolicitudKafkaEvent;
import cl.duoc.ms_barriodigital_requests.messaging.SolicitudCreadaEvent;
import cl.duoc.ms_barriodigital_requests.messaging.SolicitudEstadoEvent;
import cl.duoc.ms_barriodigital_requests.messaging.SolicitudEventPublisher;
import cl.duoc.ms_barriodigital_requests.messaging.SolicitudKafkaPublisher;
import cl.duoc.ms_barriodigital_requests.model.EstadoSolicitud;
import cl.duoc.ms_barriodigital_requests.model.SolicitudModel;
import cl.duoc.ms_barriodigital_requests.repository.SolicitudRepository;
import cl.duoc.ms_barriodigital_requests.client.CatalogClient;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class SolicitudServiceImpl implements SolicitudService {

    private final SolicitudRepository solicitudRepository;
    private final SolicitudEventPublisher eventPublisher;
    private final SolicitudKafkaPublisher kafkaPublisher;
    private final CatalogClient catalogClient;

    public SolicitudServiceImpl(SolicitudRepository solicitudRepository,
            SolicitudEventPublisher eventPublisher,
            SolicitudKafkaPublisher kafkaPublisher,
            CatalogClient catalogClient) {
        this.solicitudRepository = solicitudRepository;
        this.eventPublisher = eventPublisher;
        this.kafkaPublisher = kafkaPublisher;
        this.catalogClient = catalogClient;
    }

    @Override
    public SolicitudDTO crearSolicitud(SolicitudDTO solicitudDTO) {
        SolicitudModel model = SolicitudModel.builder()
                .tipoTramite(solicitudDTO.getTipoTramite())
                .vecinoEmail(solicitudDTO.getVecinoEmail())
                .direccion(solicitudDTO.getDireccion())
                .descripcion(solicitudDTO.getDescripcion())
                .estado(EstadoSolicitud.INGRESADO) // Estado inicial por defecto
                .build();

        SolicitudModel saved = solicitudRepository.save(model);

        // Evento para ms-notifications (despues de guardar: asi el evento ya trae el
        // id)
        eventPublisher.publicarSolicitudCreada(new SolicitudCreadaEvent(
                saved.getId(),
                saved.getTipoTramite(),
                saved.getVecinoEmail(),
                saved.getEstado().name(),
                LocalDateTime.now().toString()));

        // Evento para Kafka (streaming/auditoría)
        kafkaPublisher.publicar(crearEventoKafka(saved, "SOLICITUD_CREADA"));

        return mapToDTO(saved);
    }

    @Override
    public SolicitudDTO obtenerSolicitudPorId(Long id) {
        SolicitudModel model = solicitudRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "La solicitud no existe"));
        return mapToDTO(model);
    }

    @Override
    public List<SolicitudDTO> listarSolicitudes(EstadoSolicitud estado) {
        List<SolicitudModel> solicitudes;
        if (estado != null) {
            solicitudes = solicitudRepository.findByEstado(estado);
        } else {
            solicitudes = solicitudRepository.findAll();
        }
        return solicitudes.stream().map(this::mapToDTO).collect(Collectors.toList());
    }

    @Override
    public SolicitudDTO actualizarEstado(Long id, EstadoUpdateDTO estadoUpdateDTO) {
        SolicitudModel model = solicitudRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "La solicitud no existe"));

        // Regla de negocio: no se puede pasar a EN_TERRENO sin antes pasar por ADMITIDO
        if (estadoUpdateDTO.getStatus() == EstadoSolicitud.EN_TERRENO &&
                model.getEstado() != EstadoSolicitud.ADMITIDO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No se puede pasar a EN_TERRENO sin antes estar ADMITIDO");
        }

                EstadoSolicitud estadoAnterior = model.getEstado();

        // Al admitir, catalog debe tener cupo para este tipo de trámite.
        // Si no hay, CatalogClient lanza una excepción y no se guarda nada
        if (estadoAnterior == EstadoSolicitud.INGRESADO
                && estadoUpdateDTO.getStatus() == EstadoSolicitud.ADMITIDO) {
            catalogClient.reservarCupo(model.getTipoTramite());
        }

        model.setEstado(estadoUpdateDTO.getStatus());
        SolicitudModel updated = solicitudRepository.save(model);


        // Evento para ms-notifications
        eventPublisher.publicarCambioEstado(new SolicitudEstadoEvent(
                updated.getId(),
                estadoAnterior.name(),
                updated.getEstado().name(),
                LocalDateTime.now().toString()));

        // Evento para Kafka (streaming/auditoría)
        kafkaPublisher.publicar(crearEventoKafka(updated, "SOLICITUD_ACTUALIZADA"));

        return mapToDTO(updated);
    }

    private SolicitudKafkaEvent crearEventoKafka(SolicitudModel model, String eventType) {
        return SolicitudKafkaEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType(eventType)
                .correlationId(obtenerCorrelationId())
                .source("ms-barriodigital-requests")
                .version(1)
                .id(model.getId())
                .tipo(eventType)
                .comunaId(model.getDireccion()) // usa dirección por ahora
                .titulo(model.getTipoTramite())
                .descripcion(model.getDescripcion())
                .estado(model.getEstado().name())
                .timestamp(LocalDateTime.now().toString())
                .build();
    }

    // Usa el X-Correlation-Id de la petición si viene; si no, crea uno nuevo
    private String obtenerCorrelationId() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            String header = attrs.getRequest().getHeader("X-Correlation-Id");
            if (header != null && !header.isBlank()) {
                return header;
            }
        }
        return UUID.randomUUID().toString();
    }

    private SolicitudDTO mapToDTO(SolicitudModel model) {
        return SolicitudDTO.builder()
                .id(model.getId())
                .tipoTramite(model.getTipoTramite())
                .vecinoEmail(model.getVecinoEmail())
                .direccion(model.getDireccion())
                .descripcion(model.getDescripcion())
                .estado(model.getEstado())
                .fechaCreacion(model.getFechaCreacion())
                .fechaActualizacion(model.getFechaActualizacion())
                .build();
    }

}
