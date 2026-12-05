package com.logistics.proyect.group5.service;

import com.logistics.proyect.group5.dto.CreatePackageRequest;
import com.logistics.proyect.group5.dto.PackageResponse;
import com.logistics.proyect.group5.dto.UpdatePackageStatusRequest;
import com.logistics.proyect.group5.exception.ResourceNotFoundException;
import com.logistics.proyect.group5.exception.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class PackageService {
    private static final Set<String> PACKAGE_STATUSES = Set.of(
            "REGISTRADO", "EN_ALMACEN", "EN_TRANSITO", "EN_RUTA", "ENTREGADO", "INCIDENCIA");
    private static final String PACKAGE_SELECT = """
            SELECT p.id, p.tracking_code,
                   COALESCE(p.sender_name, sender.full_name) AS sender_name,
                   COALESCE(p.sender_phone, sender.phone) AS sender_phone, p.recipient_name AS receiver_name,
                   p.recipient_phone AS receiver_phone, p.origin_city,
                   p.destination_city, p.destination_address, p.weight_kg,
                   p.current_status::text AS status, p.created_at, p.updated_at,
                   p.order_id, o.order_number
            FROM package_schema.packages p
            LEFT JOIN auth_schema.users sender ON sender.id = p.sender_id
            LEFT JOIN public.orders o ON o.id = p.order_id
            """;
    private static final RowMapper<PackageResponse> PACKAGE_ROW_MAPPER = PackageService::mapPackage;

    private final JdbcTemplate jdbc;
    private final String originCity;

    public PackageService(JdbcTemplate jdbc,
            @Value("${app.packages.origin-city:Lima}") String originCity) {
        this.jdbc = jdbc;
        this.originCity = originCity;
    }

    @Transactional
    public PackageResponse create(CreatePackageRequest request, UUID senderId) {
        String trackingCode = generateTrackingCode();
        return jdbc.queryForObject("""
            WITH created AS (
                INSERT INTO package_schema.packages
                    (tracking_code, sender_id, sender_name, sender_phone, description,
                     recipient_name, recipient_phone, destination_address, origin_city,
                     destination_city, weight_kg)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id, tracking_code, sender_id, recipient_name, recipient_phone,
                          destination_address, origin_city, destination_city, weight_kg,
                          current_status, created_at, updated_at, sender_name, sender_phone,
                          order_id
            )
            SELECT created.id, created.tracking_code,
               COALESCE(created.sender_name, sender.full_name) AS sender_name,
                   COALESCE(created.sender_phone, sender.phone) AS sender_phone,
                   created.recipient_name AS receiver_name,
                   created.recipient_phone AS receiver_phone, created.origin_city,
                   created.destination_city, created.destination_address, created.weight_kg,
                   created.current_status::text AS status, created.created_at, created.updated_at,
                   created.order_id, orders.order_number
            FROM created
            LEFT JOIN auth_schema.users sender ON sender.id = created.sender_id
            LEFT JOIN public.orders orders ON orders.id = created.order_id
            """, PACKAGE_ROW_MAPPER, trackingCode, senderId, request.senderName().trim(),
                request.senderPhone().trim(), normalizeDescription(request.description()),
                request.receiverName().trim(), request.receiverPhone().trim(),
                request.destinationAddress().trim(), originCity.trim(),
                request.destinationCity().trim(), request.weightKg());
    }

    @Transactional
    public PackageResponse createFromOrder(UUID orderId, java.math.BigDecimal weightKg, UUID senderId) {
        OrderForPackage order = jdbc.query("""
                SELECT id, order_number, customer_full_name, customer_phone,
                       shipping_address, shipping_city, status, payment_status
                FROM public.orders
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new OrderForPackage(
                rs.getObject("id", UUID.class), rs.getString("order_number"),
                rs.getString("customer_full_name"), rs.getString("customer_phone"),
                rs.getString("shipping_address"), rs.getString("shipping_city"),
                rs.getString("status"), rs.getString("payment_status")), orderId)
                .stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado."));

        if (!"PAID".equals(order.paymentStatus()) || !"CONFIRMED".equals(order.status())) {
            throw new ConflictException("Confirma el pago manual antes de generar la guía.");
        }
        if (jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM package_schema.packages WHERE order_id = ?
                )
                """, Boolean.class, orderId)) {
            throw new ConflictException("Este pedido ya tiene una guía de envío.");
        }

        String trackingCode = generateTrackingCode();
        return jdbc.queryForObject("""
                WITH created AS (
                    INSERT INTO package_schema.packages
                        (tracking_code, sender_id, description, recipient_name,
                         recipient_phone, destination_address, origin_city,
                         destination_city, weight_kg, order_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    RETURNING id, tracking_code, sender_id, recipient_name, recipient_phone,
                              destination_address, origin_city, destination_city, weight_kg,
                              current_status, created_at, updated_at, sender_name, sender_phone,
                              order_id
                )
                SELECT created.id, created.tracking_code,
                       sender.full_name AS sender_name, sender.phone AS sender_phone,
                       created.recipient_name AS receiver_name,
                       created.recipient_phone AS receiver_phone, created.origin_city,
                       created.destination_city, created.destination_address, created.weight_kg,
                       created.current_status::text AS status, created.created_at, created.updated_at,
                       created.order_id, orders.order_number
                FROM created
                LEFT JOIN auth_schema.users sender ON sender.id = created.sender_id
                LEFT JOIN public.orders orders ON orders.id = created.order_id
                """, PACKAGE_ROW_MAPPER, trackingCode, senderId,
                "Pedido " + order.orderNumber(), order.customerFullName(), order.customerPhone(),
                order.shippingAddress(), originCity.trim(), order.shippingCity(),
                weightKg, orderId);
    }

    public List<PackageResponse> findAll(String search, String status) {
        String normalizedSearch = search == null ? "" : search.trim();
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!normalizedStatus.isEmpty() && !"ALL".equals(normalizedStatus)
                && !PACKAGE_STATUSES.contains(normalizedStatus)) {
            throw new IllegalArgumentException("Estado de envío no válido.");
        }

        StringBuilder sql = new StringBuilder(PACKAGE_SELECT).append(" WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        if (!normalizedSearch.isEmpty()) {
            sql.append("""
                     AND (p.tracking_code ILIKE ? OR sender.full_name ILIKE ?
                          OR p.recipient_name ILIKE ?)
                    """);
            String pattern = "%" + normalizedSearch + "%";
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        if (!normalizedStatus.isEmpty() && !"ALL".equals(normalizedStatus)) {
            sql.append(" AND p.current_status::text = ?");
            parameters.add(normalizedStatus);
        }
        sql.append(" ORDER BY p.created_at DESC, p.id DESC");

        return jdbc.query(sql.toString(), PACKAGE_ROW_MAPPER, parameters.toArray());
    }

    public PackageResponse findByTrackingCode(String trackingCode) {
        if (trackingCode == null || trackingCode.isBlank()) {
            throw new IllegalArgumentException("El código de seguimiento es obligatorio.");
        }

        return jdbc.query(PACKAGE_SELECT + " WHERE UPPER(p.tracking_code) = ?",
                        PACKAGE_ROW_MAPPER, trackingCode.trim().toUpperCase(Locale.ROOT))
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Envío no encontrado."));
    }

    public PackageResponse findById(UUID id) {
        if (id == null) {
            throw new IllegalArgumentException("El identificador del envío es obligatorio.");
        }

        return jdbc.query(PACKAGE_SELECT + " WHERE p.id = ?", PACKAGE_ROW_MAPPER, id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Envío no encontrado."));
    }

    /**
     * Actualiza el estado del paquete y deja el evento en el historial público.
     * {@code tracking_events.location} es obligatorio: si el cliente no envía
     * una ubicación se usa la ciudad de origen del envío.
     */
    @Transactional
    public PackageResponse updateStatus(UUID id, UpdatePackageStatusRequest request) {
        String status = normalizeStatus(request.newStatus());
        PackageResponse current = findById(id);
        String location = request.location() == null || request.location().isBlank()
                ? current.originCity()
                : request.location().trim();
        String notes = request.notes() == null || request.notes().isBlank()
                ? null
                : request.notes().trim();

        jdbc.update("""
                UPDATE package_schema.packages
                SET current_status = CAST(? AS package_schema.package_status),
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, status, id);
        jdbc.update("""
                INSERT INTO package_schema.tracking_events
                    (package_id, status, location, description)
                VALUES (?, CAST(? AS package_schema.package_status), ?, ?)
                """, id, status, location, notes);

        return findById(id);
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("El estado del envío es obligatorio.");
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!PACKAGE_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Estado de envío no válido.");
        }
        return normalized;
    }

    private static String normalizeDescription(String description) {
        return description == null || description.isBlank() ? null : description.trim();
    }

    static String generateTrackingCode() {
        return "NX-" + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 27).toUpperCase(Locale.ROOT);
    }

    private static PackageResponse mapPackage(ResultSet rs, int rowNum) throws SQLException {
        return new PackageResponse(
                rs.getObject("id", UUID.class), rs.getString("tracking_code"),
                rs.getString("sender_name"), rs.getString("sender_phone"),
                rs.getString("receiver_name"), rs.getString("receiver_phone"),
                rs.getString("origin_city"), rs.getString("destination_city"),
                rs.getString("destination_address"), rs.getBigDecimal("weight_kg"),
                rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getObject("order_id", UUID.class), rs.getString("order_number"));
    }

    private record OrderForPackage(UUID id, String orderNumber, String customerFullName,
                                   String customerPhone, String shippingAddress,
                                   String shippingCity, String status, String paymentStatus) {}
}
