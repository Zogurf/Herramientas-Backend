package com.logistics.proyect.group5.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateOrderRequest(
        @NotEmpty @Size(max = 50) List<@Valid CreateOrderItemRequest> items,
        @NotBlank @Pattern(regexp = "^\\+?[0-9][0-9\\s-]{5,19}$") String customerPhone,
        @NotBlank @Size(max = 255) String shippingAddress,
        @NotBlank @Size(max = 100) String shippingCity,
        @Size(max = 2000) String notes
) {}
