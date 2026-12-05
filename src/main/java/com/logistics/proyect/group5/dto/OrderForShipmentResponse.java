package com.logistics.proyect.group5.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record OrderForShipmentResponse(
        UUID id,
        String orderNumber,
        String status,
        String paymentStatus,
        BigDecimal total,
        String customerFullName,
        String customerPhone,
        String shippingAddress,
        String shippingCity,
        LocalDateTime createdAt
) {}
