package com.alphaz.orderflow.payment.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.simulator.SimulatedPaymentProcessor;
import com.alphaz.orderflow.payment.simulator.SimulatorProperties;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SimulatorProperties.class)
public class PaymentConfiguration {

    @Bean
    public PaymentProcessor paymentProcessor(SimulatorProperties properties) {
        return new SimulatedPaymentProcessor(properties);
    }
}
