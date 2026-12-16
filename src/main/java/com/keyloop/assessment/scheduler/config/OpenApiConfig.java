package com.keyloop.assessment.scheduler.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    @Bean
    OpenAPI schedulerOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Unified Service Scheduler API")
                        .version("v1")
                        .description("""
                                Books service appointments only when a service bay and a technician qualified for \
                                the service type are both free for the whole job, and never double-books.

                                Errors are RFC 9457 `application/problem+json` with a stable `code` and the \
                                request's `traceId`. A 409 `SLOT_UNAVAILABLE` lists `alternatives`: the next free \
                                start times. Send an `Idempotency-Key` header on POST /appointments to make retries safe."""))
                // A fixed server keeps the generated contract identical across runs (see OpenApiContractTest).
                .servers(List.of(new Server().url("http://localhost:8080").description("Local run")));
    }
}
