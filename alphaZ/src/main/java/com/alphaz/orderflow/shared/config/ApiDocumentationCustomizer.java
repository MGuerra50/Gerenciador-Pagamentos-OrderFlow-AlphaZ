package com.alphaz.orderflow.shared.config;

import java.util.List;
import java.util.Map;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MapSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

@Component
public class ApiDocumentationCustomizer implements OpenApiCustomizer {

    @Override
    public void customise(OpenAPI api) {
        api.getComponents().addSchemas("ApiProblem", problemSchema());
        api.getPaths().forEach((path, item) -> {
            if (path.startsWith("/api/v1/")) {
                item.readOperations().forEach(operation -> describeResponses(path, operation));
            }
        });
    }

    private Schema<?> problemSchema() {
        return new ObjectSchema().description("Problem Details. type ausente significa about:blank; errors é opcional e contém mensagens por campo; instance pode estar ausente. Exemplos são ilustrativos.")
                .addProperty("type", new StringSchema().format("uri").description("Opcional; quando ausente, assume about:blank").example("about:blank"))
                .addProperty("title", new StringSchema().example("Bad Request"))
                .addProperty("status", new IntegerSchema().format("int32").example(400))
                .addProperty("detail", new StringSchema().example("Revise os campos informados."))
                .addProperty("instance", new StringSchema().format("uri-reference"))
                .addProperty("errors", new MapSchema().additionalProperties(new StringSchema()))
                .required(List.of("title", "status", "detail"));
    }

    private void describeResponses(String path, Operation operation) {
        if (operation.getResponses() == null) { operation.setResponses(new ApiResponses()); }
        var responses = operation.getResponses();
        if (operation.getRequestBody() != null || (operation.getParameters() != null && !operation.getParameters().isEmpty())) {
            responses.putIfAbsent("400", new ApiResponse().description("Entrada, parâmetro ou paginação inválidos"));
        }
        if (operation.getRequestBody() != null) {
            responses.putIfAbsent("415", new ApiResponse().description("Envie o corpo com Content-Type application/json"));
        }
        if (operation.getSecurity() != null && !operation.getSecurity().isEmpty()) {
            responses.putIfAbsent("401", new ApiResponse().description("Autenticação necessária ou credenciais inválidas"));
        }
        if (path.startsWith("/api/v1/admin/")) {
            responses.putIfAbsent("403", new ApiResponse().description("Perfil ADMIN necessário"));
        }
        boolean hasRepresentation = responses.entrySet().stream().anyMatch(entry -> entry.getKey().startsWith("2")
                && entry.getValue().getContent() != null && !entry.getValue().getContent().isEmpty());
        if (hasRepresentation) {
            responses.putIfAbsent("406", new ApiResponse().description("Representação solicitada em Accept indisponível"));
        }
        responses.putIfAbsent("500", new ApiResponse().description("Falha inesperada; consulte o resultado antes de repetir uma escrita"));
        responses.forEach((code, response) -> {
            if (code.matches("[45]\\d\\d")) { describeProblem(code, response); }
        });
    }

    private void describeProblem(String code, ApiResponse response) {
        HttpStatus status = HttpStatus.valueOf(Integer.parseInt(code));
        String detail = code.equals("500") ? "Não foi possível concluir a operação." : response.getDescription();
        var media = new io.swagger.v3.oas.models.media.MediaType()
                .schema(new Schema<>().$ref("#/components/schemas/ApiProblem"))
                .example(Map.of("title", status.getReasonPhrase(), "status", status.value(), "detail", detail));
        response.setContent(new Content().addMediaType(MediaType.APPLICATION_PROBLEM_JSON_VALUE, media));
        if (code.equals("401")) {
            response.addHeaderObject("WWW-Authenticate", new Header().description("Desafio de autenticação Bearer")
                    .schema(new StringSchema().example("Bearer")));
        }
    }
}
