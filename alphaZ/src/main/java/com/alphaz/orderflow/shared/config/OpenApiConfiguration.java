package com.alphaz.orderflow.shared.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

    @Bean
    public OpenAPI orderFlowOpenApi() {
        return new OpenAPI().info(new Info().title("OrderFlow API").version("v1")
                .description("Monólito modular de pedidos e pagamentos simulados."));
    }
}
