package com.logistics.proyect.group5.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        String orderNumber,
        String status,
        String paymentStatus,
        BigDecimal total,
        LocalDateTime createdAt
) {}
