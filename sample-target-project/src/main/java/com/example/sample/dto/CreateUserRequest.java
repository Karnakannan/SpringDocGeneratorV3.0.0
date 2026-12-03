package com.example.sample.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Payload for creating a new user")
public class CreateUserRequest {

    @NotBlank
    @Size(min = 2, max = 50)
    @Schema(description = "Full name of the user", example = "Jane Doe")
    private String name;

    @NotBlank
    @Email
    @Schema(description = "Primary email address", example = "jane@example.com")
    private String email;

    @Min(18)
    private Integer age;
}
