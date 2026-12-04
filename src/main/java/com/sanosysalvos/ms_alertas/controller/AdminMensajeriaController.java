package com.sanosysalvos.ms_alertas.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ActualizarStreamRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ColaResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearColaRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearStreamRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearSuscripcionRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearTopicRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.StreamResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.SuscripcionResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.TopicResponse;
import com.sanosysalvos.ms_alertas.service.AdminMensajeriaService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;

import static com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.NOMBRE_VALIDO;

/**
 * Administrador de mensajería: crear, listar, modificar y borrar colas SQS, tópicos
 * SNS (con sus suscripciones) y streams Kinesis desde la aplicación. Cuelga de
 * /alertas para que el BFF lo enrute como el resto de ms-alertas. El acceso es solo
 * para el rol ADMINISTRADOR (ver SecurityConfig). Para borrar hay que repetir el
 * nombre en el parámetro "confirmar".
 */
@RestController
@RequestMapping("/alertas/admin/mensajeria")
@RequiredArgsConstructor
public class AdminMensajeriaController {

    private final AdminMensajeriaService servicio;

    // ---- colas SQS ----

    @GetMapping("/colas")
    public List<ColaResponse> listarColas() {
        return servicio.listarColas();
    }

    @PostMapping("/colas")
    public ResponseEntity<ColaResponse> crearCola(@Valid @RequestBody CrearColaRequest datos) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicio.crearCola(datos));
    }

    @DeleteMapping("/colas/{nombre}")
    public ResponseEntity<Void> borrarCola(
            @PathVariable @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            @RequestParam @NotBlank String confirmar) {
        servicio.borrarCola(nombre, confirmar);
        return ResponseEntity.noContent().build();
    }

    // ---- tópicos SNS y suscripciones ----

    @GetMapping("/topics")
    public List<TopicResponse> listarTopics() {
        return servicio.listarTopics();
    }

    @PostMapping("/topics")
    public ResponseEntity<TopicResponse> crearTopic(@Valid @RequestBody CrearTopicRequest datos) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicio.crearTopic(datos.nombre()));
    }

    @DeleteMapping("/topics/{nombre}")
    public ResponseEntity<Void> borrarTopic(
            @PathVariable @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            @RequestParam @NotBlank String confirmar) {
        servicio.borrarTopic(nombre, confirmar);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/topics/{nombre}/suscripciones")
    public List<SuscripcionResponse> listarSuscripciones(
            @PathVariable @Pattern(regexp = NOMBRE_VALIDO) String nombre) {
        return servicio.listarSuscripciones(nombre);
    }

    @PostMapping("/topics/{nombre}/suscripciones")
    public ResponseEntity<SuscripcionResponse> suscribir(
            @PathVariable @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            @Valid @RequestBody CrearSuscripcionRequest datos) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicio.suscribir(nombre, datos));
    }

    // el ARN de una suscripción lleva ":" y no sirve como segmento de ruta: va como parámetro
    @DeleteMapping("/suscripciones")
    public ResponseEntity<Void> desuscribir(
            @RequestParam @NotBlank @Pattern(regexp = "^arn:aws:sns:[A-Za-z0-9:_-]{1,200}$") String arn) {
        servicio.desuscribir(arn);
        return ResponseEntity.noContent().build();
    }

    // ---- streams Kinesis ----

    @GetMapping("/streams")
    public List<StreamResponse> listarStreams() {
        return servicio.listarStreams();
    }

    @PostMapping("/streams")
    public ResponseEntity<StreamResponse> crearStream(@Valid @RequestBody CrearStreamRequest datos) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicio.crearStream(datos));
    }

    @PatchMapping("/streams/{nombre}")
    public StreamResponse actualizarStream(
            @PathVariable @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            @Valid @RequestBody ActualizarStreamRequest datos) {
        return servicio.actualizarStream(nombre, datos);
    }

    @DeleteMapping("/streams/{nombre}")
    public ResponseEntity<Void> borrarStream(
            @PathVariable @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            @RequestParam @NotBlank String confirmar) {
        servicio.borrarStream(nombre, confirmar);
        return ResponseEntity.noContent().build();
    }
}
