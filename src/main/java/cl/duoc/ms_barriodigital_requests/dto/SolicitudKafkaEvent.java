package cl.duoc.ms_barriodigital_requests.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SolicitudKafkaEvent {

    // Metadatos del evento
    private String eventId;         // UUID único por evento (idempotencia)
    private String eventType;       // SOLICITUD_CREADA, SOLICITUD_ACTUALIZADA
    private String correlationId;   // sigue una misma operación entre servicios
    private String source;          // servicio que publicó
    private Integer version;        // versión del contrato

    // Datos del trámite (se mantienen para no romper a los consumidores)
    private Long id;
    private String tipo;
    private String comunaId;
    private String titulo;
    private String descripcion;
    private String estado;
    private String timestamp;
}
