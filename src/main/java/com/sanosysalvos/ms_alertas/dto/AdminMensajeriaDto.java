package com.sanosysalvos.ms_alertas.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Datos de entrada y salida del administrador de colas, tópicos y streams.
 * Los nombres solo admiten letras, números, guion y guion bajo, para no
 * mandar a AWS nada que no sea un nombre de recurso.
 */
public final class AdminMensajeriaDto {

    public static final String NOMBRE_VALIDO = "^[A-Za-z0-9_-]{1,80}$";

    private AdminMensajeriaDto() {
    }

    // ---- SQS ----

    public record CrearColaRequest(
            @NotBlank @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            // crea tambien "<nombre>-fallidos" y la enlaza con redrive de 3 recepciones, como las colas del proyecto
            boolean conColaFallidos) {
    }

    public record ColaResponse(
            String nombre,
            String url,
            int mensajesDisponibles,
            int mensajesEnProceso,
            String colaFallidosArn) {
    }

    // ---- SNS ----

    public record CrearTopicRequest(@NotBlank @Pattern(regexp = NOMBRE_VALIDO) String nombre) {
    }

    public record TopicResponse(String nombre, String arn) {
    }

    public record CrearSuscripcionRequest(
            @NotBlank @Pattern(regexp = "^(sqs|https|email)$", message = "protocolo permitido: sqs, https o email") String protocolo,
            @NotBlank @Size(max = 2048) String endpoint) {
    }

    public record SuscripcionResponse(String arn, String protocolo, String endpoint) {
    }

    // ---- Kinesis ----

    public record CrearStreamRequest(
            @NotBlank @Pattern(regexp = NOMBRE_VALIDO) String nombre,
            @Min(1) @Max(10) Integer shards) {
    }

    /** Los dos campos son opcionales: solo se cambia lo que venga informado. */
    public record ActualizarStreamRequest(
            @Min(1) @Max(10) Integer shards,
            @Min(24) @Max(168) Integer retencionHoras) {
    }

    public record StreamResponse(String nombre, String estado, int shards, int retencionHoras) {
    }
}
