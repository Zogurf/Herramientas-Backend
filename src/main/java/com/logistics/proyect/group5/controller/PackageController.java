package com.logistics.proyect.group5.controller;

import com.logistics.proyect.group5.dto.CreatePackageRequest;
import com.logistics.proyect.group5.dto.CreatePackageFromOrderRequest;
import com.logistics.proyect.group5.dto.PackageResponse;
import com.logistics.proyect.group5.dto.UpdatePackageStatusRequest;
import com.logistics.proyect.group5.model.User;
import com.logistics.proyect.group5.service.PackageService;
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
@RequestMapping("/v1/packages")
@RequiredArgsConstructor
public class PackageController {
    private final PackageService packageService;

    @PostMapping
    public ResponseEntity<PackageResponse> create(
            @Valid @RequestBody CreatePackageRequest request,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(packageService.create(request, user.getId()));
    }

    @PostMapping("/from-order/{orderId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PackageResponse> createFromOrder(
            @PathVariable UUID orderId,
            @Valid @RequestBody CreatePackageFromOrderRequest request,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(packageService.createFromOrder(orderId, request.weightKg(), user.getId()));
    }

    @GetMapping
    public ResponseEntity<List<PackageResponse>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false, defaultValue = "ALL") String status) {
        return ResponseEntity.ok(packageService.findAll(search, status));
    }

    @GetMapping("/track/{trackingCode}")
    public ResponseEntity<PackageResponse> findByTrackingCode(@PathVariable String trackingCode) {
        return ResponseEntity.ok(packageService.findByTrackingCode(trackingCode));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PackageResponse> findById(@PathVariable UUID id) {
        return ResponseEntity.ok(packageService.findById(id));
    }

    /**
     * Solo operadores pueden cambiar el estado de un envío. El evento queda
     * registrado en el historial público de tracking.
     */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','REPARTIDOR')")
    public ResponseEntity<PackageResponse> updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdatePackageStatusRequest request) {
        return ResponseEntity.ok(packageService.updateStatus(id, request));
    }
}
