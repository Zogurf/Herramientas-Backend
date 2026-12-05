package com.logistics.proyect.group5.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record CreatePackageFromOrderRequest(
        @NotNull @DecimalMin("0.01") @DecimalMax("9999.99")
        @Digits(integer = 4, fraction = 2) BigDecimal weightKg
) {}
