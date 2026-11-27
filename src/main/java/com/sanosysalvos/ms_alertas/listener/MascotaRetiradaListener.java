package com.sanosysalvos.ms_alertas.listener;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sanosysalvos.ms_alertas.dto.MascotaRetiradaEvento;
import com.sanosysalvos.ms_alertas.messaging.SqsPollingConsumer;
import com.sanosysalvos.ms_alertas.service.AlertaService;

import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Consume cola-mascota-retirada: un reporte que se rechazó o volvió a moderación no debe seguir visible en el
 * mapa de alertas (antes la alerta se creaba al reportar, con el reporte aún PENDIENTE, y ningún evento la
 * retiraba). Solo desactiva las alertas: no deja marca, porque si el reporte se vuelve a aprobar la alerta debe
 * poder crearse de nuevo (a diferencia de "eliminada" y "reunificada").
 *
 * La URL de la cola es opcional: si Terraform aún no la define, este consumidor simplemente no arranca.
 */
@Component
public class MascotaRetiradaListener extends SqsPollingConsumer {

    private static final Logger log = LoggerFactory.getLogger(MascotaRetiradaListener.class);

    private final AlertaService alertaService;
    private final ObjectMapper objectMapper;

    public MascotaRetiradaListener(
            SqsClient sqsClient,
            @Value("${sqs.cola-mascota-retirada-url:}") String queueUrl,
            @Value("${sqs.consumidor.auto-arranque:true}") boolean autoArranque,
            AlertaService alertaService,
            ObjectMapper objectMapper) {
        super(sqsClient, queueUrl, autoArranque);
        this.alertaService = alertaService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void procesar(String cuerpoMensaje) throws Exception {
        MascotaRetiradaEvento evento = objectMapper.readValue(cuerpoMensaje, MascotaRetiradaEvento.class);
        if (evento.getMascotaId() == null || evento.getMascotaId().isBlank()) {
            /* evento mal formado: reintentarlo no lo arregla; se descarta */
            log.warn("Evento mascota.retirada descartado: sin mascotaId");
            return;
        }
        alertaService.desactivarAlertas(evento.getMascotaId());
    }
}
