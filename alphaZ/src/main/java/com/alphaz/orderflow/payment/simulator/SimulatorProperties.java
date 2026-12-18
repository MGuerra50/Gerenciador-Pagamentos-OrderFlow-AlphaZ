package com.alphaz.orderflow.payment.simulator;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "orderflow.payment.simulator")
public record SimulatorProperties(boolean chargeApproved, boolean refundApproved) {
}
