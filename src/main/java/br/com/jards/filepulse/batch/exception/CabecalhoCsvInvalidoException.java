package br.com.jards.filepulse.batch.exception;

public class CabecalhoCsvInvalidoException
        extends IllegalArgumentException {

    public CabecalhoCsvInvalidoException(String mensagem) {
        super(mensagem);
    }
}