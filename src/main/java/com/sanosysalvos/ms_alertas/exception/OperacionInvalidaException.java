package com.sanosysalvos.ms_alertas.exception;

/** La solicitud es válida de forma pero no se puede cumplir (por ejemplo, un borrado sin confirmar). Responde 400. */
public class OperacionInvalidaException extends RuntimeException {

    public OperacionInvalidaException(String mensaje) {
        super(mensaje);
    }
}
