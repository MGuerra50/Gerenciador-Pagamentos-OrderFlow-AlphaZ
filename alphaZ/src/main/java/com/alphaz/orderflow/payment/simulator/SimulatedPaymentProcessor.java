package com.alphaz.orderflow.payment.simulator;

import com.alphaz.orderflow.payment.api.ChargeCommand;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.payment.api.RefundCommand;

public class SimulatedPaymentProcessor implements PaymentProcessor {

    private final SimulatorProperties properties;

    public SimulatedPaymentProcessor(SimulatorProperties properties) {
        this.properties = properties;
    }

    @Override
    public ProcessingResult charge(ChargeCommand command) {
        return decide(properties.chargeApproved(), "sim-charge-" + command.paymentId());
    }

    @Override
    public ProcessingResult refund(RefundCommand command) {
        return decide(properties.refundApproved(), "sim-refund-" + command.refundId());
    }

    private ProcessingResult decide(boolean approved, String reference) {
        return new ProcessingResult(approved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED,
                reference, approved ? "SIMULATED_APPROVAL" : "SIMULATED_DECLINE");
    }
}
