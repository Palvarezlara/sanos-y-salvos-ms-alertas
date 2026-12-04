package com.sanosysalvos.ms_alertas.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ColaResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.StreamResponse;
import com.sanosysalvos.ms_alertas.exception.ResourceNotFoundException;
import com.sanosysalvos.ms_alertas.service.AdminMensajeriaService;

import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;

/*
 * Seguridad y validación del administrador de mensajería, con el contexto completo (SecurityConfig
 * real) y el servicio mockeado. Cubre lo que exige CLAUDE.md: prueba positiva, rechazo sin
 * autenticación o sin rol, y entradas inválidas.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminMensajeriaControllerSeguridadTest {

    private static final String BASE = "/alertas/admin/mensajeria";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminMensajeriaService servicio;

    private RequestPostProcessor usuarioComun() {
        return jwt().authorities(new SimpleGrantedAuthority("SCOPE_openid"));
    }

    private RequestPostProcessor administrador() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMINISTRADOR"));
    }

    // ---- acceso: solo administradores ----

    @Test
    void sinTokenDevuelve401EnTodasLasRutas() throws Exception {
        mockMvc.perform(get(BASE + "/colas")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/topics")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/streams")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(BASE + "/colas/cola-x").param("confirmar", "cola-x")).andExpect(status().isUnauthorized());
        verifyNoInteractions(servicio);
    }

    @Test
    void conUsuarioComunDevuelve403EnTodasLasRutas() throws Exception {
        mockMvc.perform(get(BASE + "/colas").with(usuarioComun())).andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/colas").with(usuarioComun()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"cola-x\"}")).andExpect(status().isForbidden());
        mockMvc.perform(delete(BASE + "/streams/s").with(usuarioComun()).param("confirmar", "s"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(servicio);
    }

    // ---- camino feliz como administrador ----

    @Test
    void listarColas_comoAdministradorDevuelve200() throws Exception {
        when(servicio.listarColas()).thenReturn(List.of(new ColaResponse("cola-x", "http://u/cola-x", 2, 0, null)));

        mockMvc.perform(get(BASE + "/colas").with(administrador()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nombre").value("cola-x"))
                .andExpect(jsonPath("$[0].mensajesDisponibles").value(2));
    }

    @Test
    void crearCola_comoAdministradorDevuelve201() throws Exception {
        when(servicio.crearCola(any())).thenReturn(new ColaResponse("cola-x", "http://u/cola-x", 0, 0, null));

        mockMvc.perform(post(BASE + "/colas").with(administrador()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"cola-x\",\"conColaFallidos\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value("cola-x"));
    }

    @Test
    void actualizarStream_comoAdministradorDevuelve200() throws Exception {
        when(servicio.actualizarStream(any(), any())).thenReturn(new StreamResponse("s", "ACTIVE", 2, 48));

        mockMvc.perform(patch(BASE + "/streams/s").with(administrador()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shards\":2,\"retencionHoras\":48}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shards").value(2));
    }

    @Test
    void borrarCola_confirmadaDevuelve204() throws Exception {
        mockMvc.perform(delete(BASE + "/colas/cola-x").with(administrador()).param("confirmar", "cola-x"))
                .andExpect(status().isNoContent());
        verify(servicio).borrarCola("cola-x", "cola-x");
    }

    // ---- entradas inválidas ----

    @Test
    void borrar_sinParametroConfirmarDevuelve400() throws Exception {
        mockMvc.perform(delete(BASE + "/colas/cola-x").with(administrador())).andExpect(status().isBadRequest());
        verifyNoInteractions(servicio);
    }

    @Test
    void crearCola_conNombreInvalidoDevuelve400() throws Exception {
        mockMvc.perform(post(BASE + "/colas").with(administrador()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"../etc/passwd\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/colas").with(administrador()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"\"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(servicio);
    }

    @Test
    void crearStream_conShardsFueraDeRangoDevuelve400() throws Exception {
        mockMvc.perform(post(BASE + "/streams").with(administrador()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"s\",\"shards\":500}")).andExpect(status().isBadRequest());
        verifyNoInteractions(servicio);
    }

    @Test
    void suscribir_conProtocoloNoPermitidoDevuelve400() throws Exception {
        mockMvc.perform(post(BASE + "/topics/sanos-eventos/suscripciones").with(administrador())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"protocolo\":\"sms\",\"endpoint\":\"+56911111111\"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(servicio);
    }

    @Test
    void borrarSuscripcion_conArnInvalidoDevuelve400() throws Exception {
        mockMvc.perform(delete(BASE + "/suscripciones").with(administrador()).param("arn", "no-es-un-arn"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(servicio);
    }

    @Test
    void borrar_conNombreInvalidoEnLaRutaDevuelve400() throws Exception {
        mockMvc.perform(delete(BASE + "/colas/nombre%20con%20espacios").with(administrador()).param("confirmar", "x"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(servicio);
    }

    @Test
    void jsonMalformadoDevuelve400NoUn500() throws Exception {
        mockMvc.perform(post(BASE + "/colas").with(administrador()).contentType(MediaType.APPLICATION_JSON)
                .content("{no es json")).andExpect(status().isBadRequest());
    }

    // ---- errores del servicio ----

    @Test
    void recursoInexistenteDevuelve404() throws Exception {
        doThrow(new ResourceNotFoundException("Cola no encontrada: x")).when(servicio).borrarCola("x", "x");

        mockMvc.perform(delete(BASE + "/colas/x").with(administrador()).param("confirmar", "x"))
                .andExpect(status().isNotFound());
    }

    @Test
    void siElLaboratorioNiegaLaOperacionDevuelve403ConElCodigoDeAws() throws Exception {
        AwsServiceException denegado = AwsServiceException.builder()
                .statusCode(403)
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("AccessDenied").build())
                .message("detalle interno que no debe salir")
                .build();
        doThrow(denegado).when(servicio).borrarStream("s", "s");

        mockMvc.perform(delete(BASE + "/streams/s").with(administrador()).param("confirmar", "s"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigoAws").value("AccessDenied"))
                .andExpect(jsonPath("$.mensaje").value("AWS rechazó la operación"));
    }
}
