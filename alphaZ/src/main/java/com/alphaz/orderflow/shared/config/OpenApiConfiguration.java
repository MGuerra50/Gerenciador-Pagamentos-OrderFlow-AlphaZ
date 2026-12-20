package com.alphaz.orderflow.shared.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public WebMvcConfigurer swaggerRootRedirect() {
        return new WebMvcConfigurer() {
            @Override
            public void addViewControllers(ViewControllerRegistry registry) {
                registry.addRedirectViewController("/", "/swagger-ui/index.html");
            }
        };
    }

    @Bean
    public OpenAPI orderFlowOpenApi() {
        return new OpenAPI().info(new Info().title("OrderFlow API").version("v1")
                .description("""
                        Monólito modular de pedidos e pagamentos simulados, em BRL.
                        Cadastre um CUSTOMER e autentique em /api/v1/auth/login; use o accessToken em Authorize (Bearer).
                        As rotas /api/v1/admin exigem ADMIN provisionado explicitamente, sem credencial padrão.
                        Páginas começam em 0, padrão 20 e máximo 100; datas de filtros usam fuso/UTC e intervalo [início, fim).
                        Compra exige Idempotency-Key UUID por usuário: preserve chave/itens em reenvios após resposta incerta.
                        O replay retorna 201 e o recibo original, que pode diferir do estado atual consultado por GET.
                        Recusas de pagamento/estorno são resultados comerciais dentro de respostas 201/200; confira os estados.
                        Erros usam application/problem+json. A documentação não reserva estoque nem garante cobrança externa.
                        """))
                .components(new Components().addSecuritySchemes("bearerAuth",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
