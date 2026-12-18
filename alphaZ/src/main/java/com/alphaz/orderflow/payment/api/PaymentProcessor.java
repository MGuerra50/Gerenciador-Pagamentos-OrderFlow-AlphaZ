package com.alphaz.orderflow.payment.api;

public interface PaymentProcessor {

    ProcessingResult charge(ChargeCommand command);

    ProcessingResult refund(RefundCommand command);
}
