package com.cinepulse.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Springdoc OpenAPI specification (Swagger UI enabled strictly in {@code dev} profile).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI cinepulseOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("CinePulse API")
                        .version("v1")
                        .description("CinePulse movie ticket booking platform REST API"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .name("bearerAuth")
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
