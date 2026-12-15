package com.alphaz.orderflow.identity.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.alphaz.orderflow.identity.validation.Utf8ByteLength;

public record RegisterUserRequest(
        @NotBlank(message = "Informe o nome.")
        @Size(max = 120, message = "O nome deve ter no máximo 120 caracteres.")
        @Schema(example = "Matheus")
        String name,

        @NotBlank(message = "Informe o e-mail.")
        @Email(message = "Informe um e-mail válido.")
        @Size(max = 254, message = "O e-mail deve ter no máximo 254 caracteres.")
        @Schema(example = "matheus@example.com")
        String email,

        @NotBlank(message = "Informe a senha.")
        @Size(min = 8, max = 72, message = "A senha deve ter entre 8 e 72 caracteres, respeitando o limite de bytes.")
        @Utf8ByteLength(max = 72, message = "A senha deve ter no máximo 72 bytes em UTF-8.")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
                description = "Mínimo de 8 caracteres e máximo de 72 bytes em UTF-8. A senha não é normalizada.")
        String password) {

    public RegisterUserRequest {
        if (name != null) {
            name = name.strip();
        }
        if (email != null) {
            email = email.strip();
        }
    }

    @Override
    public String toString() {
        return "RegisterUserRequest[redacted]";
    }
}
