package com.sanosysalvos.ms_alertas.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sanosysalvos.ms_alertas.service.AlertaService;

import software.amazon.awssdk.services.sqs.SqsClient;

@ExtendWith(MockitoExtension.class)
class MascotaRetiradaListenerTest {

    @Mock
    private AlertaService alertaService;

    @Mock
    private SqsClient sqsClient;

    private MascotaRetiradaListener listener;

    @BeforeEach
    void setUp() {
        listener = new MascotaRetiradaListener(sqsClient, "http://dummy/cola-mascota-retirada", false,
                alertaService, new ObjectMapper());
    }

    @Test
    void desactivaLasAlertasSinDejarMarcaDeCierre() throws Exception {
        listener.procesar("{\"mascotaId\":\"mascota-5\"}");

        /* no usa desactivarPorMascota: ese deja la marca "cerrada" y el reporte ya no podría volver a tener alerta */
        verify(alertaService).desactivarAlertas("mascota-5");
        verify(alertaService, never()).desactivarPorMascota(any(), any());
    }

    @Test
    void descartaUnEventoSinMascotaId() throws Exception {
        listener.procesar("{}");
        listener.procesar("{\"mascotaId\":\"  \"}");

        verify(alertaService, never()).desactivarAlertas(any());
    }
}
