package com.alphaz.orderflow.identity.bootstrap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;

@Component
@Profile("bootstrap-admin")
@EnableConfigurationProperties(AdminBootstrapProperties.class)
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AdministratorProvisioner provisioner;
    private final AdminBootstrapProperties properties;
    private final Environment environment;

    public AdminBootstrapRunner(AdministratorProvisioner provisioner, AdminBootstrapProperties properties,
            Environment environment) {
        this.provisioner = provisioner;
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!"none".equalsIgnoreCase(environment.getProperty("spring.main.web-application-type"))) {
            throw new IllegalStateException("Execute bootstrap-admin explicitamente com web-application-type=none.");
        }
        boolean created = provisioner.provisionFirstAdministrator(
                new RegisterUserRequest(properties.name(), properties.email(), properties.password()));
        log.info(created ? "Primeiro administrador provisionado." : "Administrador já provisionado; nenhuma alteração.");
    }
}
