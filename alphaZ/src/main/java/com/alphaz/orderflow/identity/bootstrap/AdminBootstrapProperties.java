package com.alphaz.orderflow.identity.bootstrap;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "orderflow.bootstrap")
public record AdminBootstrapProperties(String name, String email, String password) {

    @Override
    public String toString() {
        return "AdminBootstrapProperties[redacted]";
    }
}
