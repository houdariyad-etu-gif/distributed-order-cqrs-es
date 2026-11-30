package ma.enset.distributedorders.order.query.web;

import ma.enset.distributedorders.order.query.readmodel.OrderLineView;
import ma.enset.distributedorders.order.query.readmodel.OrderLineViewRepository;
import ma.enset.distributedorders.order.query.readmodel.OrderView;
import ma.enset.distributedorders.order.query.readmodel.OrderViewRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read side of Order-Service. Shapes follow the screens, not the aggregate: a list returns the
 * header only, a detail returns header plus lines. That freedom is the payoff of CQRS — a new
 * query is added here without touching a line of command-side code.
 */
@RestController
@RequestMapping("/api")
public class OrderQueryController {

    private final OrderViewRepository orders;
    private final OrderLineViewRepository lines;

    public OrderQueryController(OrderViewRepository orders, OrderLineViewRepository lines) {
        this.orders = orders;
        this.lines = lines;
    }

    /** Header, its lines, and the sum recomputed from them so the UI can flag a mismatch. */
    public record OrderDetail(OrderView order, List<OrderLineView> lines, BigDecimal computedTotal) {}

    @GetMapping("/orders")
    public Page<OrderView> list(@RequestParam(required = false) String customerId,
                                @RequestParam(required = false) String status,
                                @RequestParam(required = false) String q,
                                @RequestParam(required = false) String from,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(size, 200),
                Sort.by(Sort.Direction.DESC, "orderDate"));
        return orders.filter(blankToNull(q), blankToNull(customerId), blankToNull(status),
                parseDate(from), pageable);
    }

    @GetMapping("/orders/{id}")
    public ResponseEntity<?> detail(@PathVariable String id) {
        return orders.findById(id)
                .<ResponseEntity<?>>map(o -> {
                    List<OrderLineView> its = lines.findByOrderId(id);
                    BigDecimal sum = its.stream().map(OrderLineView::getLineTotal)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    return ResponseEntity.ok(new OrderDetail(o, its, sum));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/orders/{id}/lines")
    public List<OrderLineView> linesOf(@PathVariable String id) {
        return lines.findByOrderId(id);
    }

    /**
     * Under /api/orders, not /api/customers: the gateway routes by path prefix and
     * /api/customers/** belongs to Customer-Service. Same rows, honest namespace.
     */
    @GetMapping("/orders/by-customer/{customerId}")
    public List<OrderView> ofCustomer(@PathVariable String customerId) {
        return orders.findByCustomerId(customerId);
    }

    @GetMapping("/orders/recent")
    public List<OrderView> recent(@RequestParam(defaultValue = "10") int limit) {
        return orders.findAll(PageRequest.of(0, Math.min(limit, 100),
                Sort.by(Sort.Direction.DESC, "orderDate"))).getContent();
    }

    /**
     * How many orders sit in CREATED is the number that tells you the saga or the inventory
     * reply path has stopped keeping up — something no single-service metric would reveal.
     */
    @GetMapping("/orders/stats")
    public Map<String, Object> stats() {
        Map<String, Object> byStatus = new LinkedHashMap<>();
        for (Object[] row : orders.countGroupedByStatus()) {
            byStatus.put(String.valueOf(row[0]), row[1]);
        }
        return Map.of(
                "total", orders.count(),
                "byStatus", byStatus,
                "revenueActivated", orders.sumByStatus("ACTIVATED"),
                "revenueDelivered", orders.sumByStatus("DELIVERED"),
                "awaitingStock", orders.findByStatus("CREATED", PageRequest.of(0, 1)).getTotalElements());
    }

    private static LocalDateTime parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim()).atStartOfDay();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
