package com.alphaz.orderflow.payment.api;

public record ProcessingResult(ProcessingStatus status, String reference, String code) {

    public ProcessingResult {
        if (status == null || status == ProcessingStatus.PENDING || reference == null || reference.isBlank()
                || reference.length() > 100 || code == null || code.isBlank() || code.length() > 80) {
            throw new IllegalArgumentException("O processador deve retornar uma decisão final, referência e código válidos.");
        }
    }
}
