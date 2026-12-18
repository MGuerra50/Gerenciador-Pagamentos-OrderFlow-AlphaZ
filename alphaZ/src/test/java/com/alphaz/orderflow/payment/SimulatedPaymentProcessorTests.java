package com.alphaz.orderflow.payment;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.alphaz.orderflow.payment.api.ChargeCommand;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.payment.api.RefundCommand;
import com.alphaz.orderflow.payment.simulator.SimulatedPaymentProcessor;
import com.alphaz.orderflow.payment.simulator.SimulatorProperties;

import static org.junit.jupiter.api.Assertions.*;

class SimulatedPaymentProcessorTests {

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void decisionsAreIndependentAndDeterministicThroughInterface(boolean chargeApproved, boolean refundApproved) {
        PaymentProcessor processor = new SimulatedPaymentProcessor(new SimulatorProperties(chargeApproved, refundApproved));
        UUID paymentId = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        var chargeCommand = new ChargeCommand(paymentId, UUID.randomUUID(), new BigDecimal("20.00"), "BRL");
        var charged = processor.charge(chargeCommand);
        var refundCommand = new RefundCommand(refundId, paymentId, charged.reference(), chargeCommand.amount(), "BRL");
        var refunded = processor.refund(refundCommand);
        assertEquals(chargeApproved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED, charged.status());
        assertEquals(refundApproved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED, refunded.status());
        assertEquals("sim-charge-" + paymentId, charged.reference());
        assertEquals("sim-refund-" + refundId, refunded.reference());
        assertEquals(charged, processor.charge(chargeCommand));
        assertEquals(refunded, processor.refund(refundCommand));
    }
}
