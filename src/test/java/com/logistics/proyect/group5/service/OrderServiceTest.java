package com.logistics.proyect.group5.service;

import com.logistics.proyect.group5.dto.CreateOrderItemRequest;
import com.logistics.proyect.group5.dto.CreateOrderRequest;
import com.logistics.proyect.group5.dto.OrderResponse;
import com.logistics.proyect.group5.exception.ConflictException;
import com.logistics.proyect.group5.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    @Mock
    private JdbcTemplate jdbc;

    private OrderService service;

    @BeforeEach
    void setUp() {
        service = new OrderService(jdbc);
    }

    @Test
    void createsPendingOrderUsingServerProductPriceAndAuthenticatedUser() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        User user = User.builder().id(userId).fullName("Cliente").email("cliente@example.com").build();
        CreateOrderRequest request = new CreateOrderRequest(
                List.of(new CreateOrderItemRequest(productId, 2)),
                "+51912345678", "Calle 123", "Lima", null);

        when(jdbc.query(contains("FROM store_schema.products"), anyRowMapper(), eq(productId)))
                .thenAnswer(invocation -> List.of(((RowMapper<?>) invocation.getArgument(1))
                        .mapRow(productResultSet(productId, "Teclado", "12.50", 5), 1)));
        when(jdbc.queryForObject(contains("INSERT INTO public.orders"), anyRowMapper(),
                any(Object[].class))).thenAnswer(invocation -> {
                    Object[] parameters = Arrays.copyOfRange(invocation.getArguments(), 2,
                            invocation.getArguments().length);
                    assertEquals(userId, parameters[0]);
                    assertEquals(new BigDecimal("25.00"), parameters[1]);
                    assertEquals("Cliente", parameters[2]);
                    assertEquals("cliente@example.com", parameters[3]);
                    assertTrue(invocation.<String>getArgument(0).contains("'MANUAL'"));
                    return ((RowMapper<?>) invocation.getArgument(1))
                            .mapRow(orderResultSet(orderId, "PED-000001", "PENDING", "PENDING", "25.00"), 1);
                });

        OrderResponse response = service.create(request, user);

        assertEquals(orderId, response.id());
        assertEquals("PED-000001", response.orderNumber());
        assertEquals(new BigDecimal("25.00"), response.total());
        verify(jdbc).update(contains("INSERT INTO public.order_items"), eq(orderId),
                eq(productId), eq(2), eq(new BigDecimal("12.50")), eq(new BigDecimal("25.00")));
    }

    @Test
    void rejectsDuplicateProductsBeforeCreatingOrder() throws Exception {
        UUID productId = UUID.randomUUID();
        User user = User.builder().id(UUID.randomUUID()).fullName("Cliente")
                .email("cliente@example.com").build();
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(productId, 1),
                new CreateOrderItemRequest(productId, 1)),
                "+51912345678", "Calle 123", "Lima", null);
        when(jdbc.query(contains("FROM store_schema.products"), anyRowMapper(), eq(productId)))
                .thenAnswer(invocation -> List.of(((RowMapper<?>) invocation.getArgument(1))
                        .mapRow(productResultSet(productId, "Teclado", "12.50", 5), 1)));

        assertThrows(IllegalArgumentException.class, () -> service.create(request, user));
        verify(jdbc, never()).queryForObject(contains("INSERT INTO public.orders"),
                anyRowMapper(), any(Object[].class));
    }

    @Test
    void manualPaymentIsIdempotentAndDoesNotDeductStockTwice() throws Exception {
        UUID orderId = UUID.randomUUID();
        OrderResponse alreadyPaid = order(orderId, "PAID", "CONFIRMED");
        when(jdbc.query(contains("FROM public.orders"), anyRowMapper(), eq(orderId)))
                .thenAnswer(invocation -> List.of(alreadyPaid));

        OrderResponse response = service.confirmManualPayment(orderId);

        assertEquals("PAID", response.paymentStatus());
        verify(jdbc, never()).query(contains("FROM public.order_items"),
                anyRowMapper(), eq(orderId));
        verify(jdbc, never()).update(contains("UPDATE store_schema.products"),
                anyInt(), any(UUID.class), anyInt());
    }

    @Test
    void manualPaymentDoesNotConfirmWhenStockIsInsufficient() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        OrderResponse pending = order(orderId, "PENDING", "PENDING");
        when(jdbc.query(contains("FROM public.orders"), anyRowMapper(), eq(orderId)))
                .thenAnswer(invocation -> List.of(pending));
        when(jdbc.query(contains("FROM public.order_items"), anyRowMapper(), eq(orderId)))
                .thenAnswer(invocation -> List.of(((RowMapper<?>) invocation.getArgument(1))
                        .mapRow(orderLineResultSet(productId, 2), 1)));
        when(jdbc.update(contains("UPDATE store_schema.products"), eq(2), eq(productId), eq(2)))
                .thenReturn(0);

        assertThrows(ConflictException.class, () -> service.confirmManualPayment(orderId));
        verify(jdbc, never()).queryForObject(contains("UPDATE public.orders"),
                anyRowMapper(), eq(orderId));
    }

    @SuppressWarnings("unchecked")
    private static RowMapper<Object> anyRowMapper() {
        return any(RowMapper.class);
    }

    private static ResultSet productResultSet(UUID id, String name, String price, int stock)
            throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("id", UUID.class)).thenReturn(id);
        when(rs.getString("name")).thenReturn(name);
        when(rs.getBigDecimal("price")).thenReturn(new BigDecimal(price));
        when(rs.getInt("stock")).thenReturn(stock);
        return rs;
    }

    private static ResultSet orderResultSet(UUID id, String number, String status,
            String paymentStatus, String total) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("id", UUID.class)).thenReturn(id);
        when(rs.getString("order_number")).thenReturn(number);
        when(rs.getString("status")).thenReturn(status);
        when(rs.getString("payment_status")).thenReturn(paymentStatus);
        when(rs.getBigDecimal("total")).thenReturn(new BigDecimal(total));
        when(rs.getObject("created_at", LocalDateTime.class)).thenReturn(LocalDateTime.now());
        return rs;
    }

    private static ResultSet orderLineResultSet(UUID productId, int quantity) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("product_id", UUID.class)).thenReturn(productId);
        when(rs.getInt("quantity")).thenReturn(quantity);
        return rs;
    }

    private static OrderResponse order(UUID id, String paymentStatus, String status) {
        return new OrderResponse(id, "PED-000001", status, paymentStatus,
                new BigDecimal("25.00"), LocalDateTime.now());
    }
}
