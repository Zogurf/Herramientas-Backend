package com.logistics.proyect.group5.controller;

import com.logistics.proyect.group5.dto.CreateOrderRequest;
import com.logistics.proyect.group5.dto.OrderForShipmentResponse;
import com.logistics.proyect.group5.dto.OrderResponse;
import com.logistics.proyect.group5.model.User;
import com.logistics.proyect.group5.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<OrderResponse> create(
            @Valid @RequestBody CreateOrderRequest request,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(orderService.create(request, user));
    }

    @GetMapping("/manage")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<OrderForShipmentResponse>> findForShipment() {
        return ResponseEntity.ok(orderService.findForShipment());
    }

    @PostMapping("/{orderId}/confirm-manual-payment")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<OrderResponse> confirmManualPayment(@PathVariable UUID orderId) {
        return ResponseEntity.ok(orderService.confirmManualPayment(orderId));
    }
}
