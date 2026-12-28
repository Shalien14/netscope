package com.netscope.api;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(info = @Info(
        title = "NetScope API",
        version = "1.0.0",
        description = "REST API for network discovery, monitoring, health intelligence, and Sentinel diagnostics."))
public class ApiDocumentationConfiguration {
    @Bean
    OpenApiCustomizer standardErrorResponses() {
        return openApi -> openApi.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
            operation.getResponses().addApiResponse("500", errorResponse(
                    "Unexpected server error. Internal exception details are not returned."));
            operation.getResponses().addApiResponse("401", errorResponse(
                    "Authentication is required when remote API access is enabled."));
            operation.getResponses().addApiResponse("403", errorResponse(
                    "The request is not allowed by the configured security or CORS policy."));
        }));
    }

    private ApiResponse errorResponse(String description) {
        return new ApiResponse().description(description)
                .content(new io.swagger.v3.oas.models.media.Content().addMediaType("application/json",
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiErrorResponse"))));
    }
}
