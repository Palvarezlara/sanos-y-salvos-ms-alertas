package com.sanosysalvos.ms_alertas.dto;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Espejo de com.duoc.ms_mascotas.DTO.MascotaRetiradaEvento: ms-mascotas lo publica cuando un reporte deja de
 * estar publicado SIN haberse cerrado (lo rechazó un administrador, o volvió a moderación porque su dueño cambió
 * la foto, el texto o la zona). A diferencia de "eliminada" y "reunificada", no es definitivo: si el reporte se
 * aprueba otra vez llega un nuevo "mascota.reportada" y la alerta se vuelve a crear.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MascotaRetiradaEvento implements Serializable {
    private String mascotaId;
}
