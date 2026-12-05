package com.logistics.proyect.group5.service;

import com.logistics.proyect.group5.dto.CreateOrderItemRequest;
import com.logistics.proyect.group5.dto.CreateOrderRequest;
import com.logistics.proyect.group5.dto.OrderForShipmentResponse;
import com.logistics.proyect.group5.dto.OrderResponse;
import com.logistics.proyect.group5.exception.ConflictException;
import com.logistics.proyect.group5.exception.ResourceNotFoundException;
import com.logistics.proyect.group5.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {
    private static final RowMapper<ProductForOrder> PRODUCT_MAPPER = OrderService::mapProduct;
    private static final RowMapper<OrderResponse> ORDER_MAPPER = OrderService::mapOrder;
    private static final RowMapper<OrderForShipmentResponse> SHIPMENT_ORDER_MAPPER =
            OrderService::mapOrderForShipment;

    private final JdbcTemplate jdbc;

    @Transactional
    public OrderResponse create(CreateOrderRequest request, User user) {
        Set<UUID> productIds = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        List<ProductForOrder> products = new java.util.ArrayList<>();

        for (CreateOrderItemRequest item : request.items()) {
            if (!productIds.add(item.productId())) {
                throw new IllegalArgumentException("El pedido contiene productos repetidos.");
            }
            ProductForOrder product = jdbc.query("""
                    SELECT id, name, price, stock
                    FROM store_schema.products
                    WHERE id = ? AND is_active = TRUE
                    FOR UPDATE
                    """, PRODUCT_MAPPER, item.productId()).stream().findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Uno de los productos ya no está disponible."));
            if (product.stock() < item.quantity()) {
                throw new ConflictException(
                        "Stock insuficiente para " + product.name() + ".");
            }
            products.add(product);
            total = total.add(product.price().multiply(BigDecimal.valueOf(item.quantity())));
        }

        OrderResponse order = jdbc.queryForObject("""
                INSERT INTO public.orders
                    (user_id, total, status, payment_method, payment_status,
                     customer_full_name, customer_email, customer_phone,
                     shipping_address, shipping_city, notes)
                VALUES (?, ?, 'PENDING', 'MANUAL', 'PENDING', ?, ?, ?, ?, ?, ?)
                RETURNING id, order_number, status, payment_status, total, created_at
                """, ORDER_MAPPER, user.getId(), total, user.getFullName(), user.getEmail(),
                request.customerPhone().trim(), request.shippingAddress().trim(),
                request.shippingCity().trim(), normalizeNotes(request.notes()));

        for (int i = 0; i < request.items().size(); i++) {
            CreateOrderItemRequest item = request.items().get(i);
            BigDecimal unitPrice = products.get(i).price();
            jdbc.update("""
                    INSERT INTO public.order_items
                        (order_id, product_id, quantity, unit_price, subtotal)
                    VALUES (?, ?, ?, ?, ?)
                    """, order.id(), item.productId(), item.quantity(), unitPrice,
                    unitPrice.multiply(BigDecimal.valueOf(item.quantity())));
        }
        return order;
    }

    @Transactional(readOnly = true)
    public List<OrderForShipmentResponse> findForShipment() {
        return jdbc.query("""
                SELECT o.id, o.order_number, o.status, o.payment_status, o.total,
                       o.customer_full_name, o.customer_phone, o.shipping_address,
                       o.shipping_city, o.created_at
                FROM public.orders o
                WHERE o.status <> 'CANCELLED'
                  AND NOT EXISTS (
                      SELECT 1 FROM package_schema.packages p WHERE p.order_id = o.id
                  )
                ORDER BY o.created_at DESC, o.id DESC
                """, SHIPMENT_ORDER_MAPPER);
    }

    @Transactional
    public OrderResponse confirmManualPayment(UUID orderId) {
        OrderResponse order = jdbc.query("""
                SELECT id, order_number, status, payment_status, total, created_at
                FROM public.orders
                WHERE id = ?
                FOR UPDATE
                """, ORDER_MAPPER, orderId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado."));

        if ("PAID".equals(order.paymentStatus())) {
            return order;
        }
        if (!"PENDING".equals(order.paymentStatus()) || "CANCELLED".equals(order.status())) {
            throw new ConflictException("El pedido no está pendiente de pago.");
        }

        List<OrderLine> lines = jdbc.query("""
                SELECT product_id, quantity
                FROM public.order_items
                WHERE order_id = ?
                ORDER BY product_id
                """, (rs, rowNum) -> new OrderLine(
                rs.getObject("product_id", UUID.class), rs.getInt("quantity")), orderId);
        for (OrderLine line : lines) {
            int updated = jdbc.update("""
                    UPDATE store_schema.products
                    SET stock = stock - ?
                    WHERE id = ? AND is_active = TRUE AND stock >= ?
                    """, line.quantity(), line.productId(), line.quantity());
            if (updated != 1) {
                throw new ConflictException(
                        "No hay stock suficiente para confirmar el pago de este pedido.");
            }
        }

        return jdbc.queryForObject("""
                UPDATE public.orders
                SET payment_status = 'PAID', status = 'CONFIRMED'
                WHERE id = ?
                RETURNING id, order_number, status, payment_status, total, created_at
                """, ORDER_MAPPER, orderId);
    }

    private static String normalizeNotes(String notes) {
        return notes == null || notes.isBlank() ? null : notes.trim();
    }

    private static ProductForOrder mapProduct(ResultSet rs, int rowNum) throws SQLException {
        return new ProductForOrder(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getBigDecimal("price"), rs.getInt("stock"));
    }

    private static OrderResponse mapOrder(ResultSet rs, int rowNum) throws SQLException {
        return new OrderResponse(rs.getObject("id", UUID.class), rs.getString("order_number"),
                rs.getString("status"), rs.getString("payment_status"),
                rs.getBigDecimal("total"), rs.getObject("created_at", LocalDateTime.class));
    }

    private static OrderForShipmentResponse mapOrderForShipment(ResultSet rs, int rowNum)
            throws SQLException {
        return new OrderForShipmentResponse(rs.getObject("id", UUID.class),
                rs.getString("order_number"), rs.getString("status"),
                rs.getString("payment_status"), rs.getBigDecimal("total"),
                rs.getString("customer_full_name"), rs.getString("customer_phone"),
                rs.getString("shipping_address"), rs.getString("shipping_city"),
                rs.getObject("created_at", LocalDateTime.class));
    }

    private record ProductForOrder(UUID id, String name, BigDecimal price, int stock) {}
    private record OrderLine(UUID productId, int quantity) {}
}
