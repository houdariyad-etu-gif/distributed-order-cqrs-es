package ma.enset.distributedorders.inventory.query.projection;

import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.event.EventTypes;
import ma.enset.distributedorders.inventory.query.readmodel.CategoryView;
import ma.enset.distributedorders.inventory.query.readmodel.CategoryViewRepository;
import ma.enset.distributedorders.inventory.query.readmodel.ProductView;
import ma.enset.distributedorders.inventory.query.readmodel.ProductViewRepository;
import ma.enset.distributedorders.inventory.query.readmodel.StockReservationRepository;
import ma.enset.distributedorders.inventory.query.readmodel.StockReservationView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;

@Service
public class InventoryProjectionService {

    private static final Logger log = LoggerFactory.getLogger(InventoryProjectionService.class);

    private final ProductViewRepository products;
    private final CategoryViewRepository categories;
    private final StockReservationRepository reservations;

    public InventoryProjectionService(ProductViewRepository products,
                                      CategoryViewRepository categories,
                                      StockReservationRepository reservations) {
        this.products = products;
        this.categories = categories;
        this.reservations = reservations;
    }

    @Transactional
    public void apply(EventEnvelope envelope) {
        switch (envelope.eventType()) {
            case EventTypes.CATEGORY_CREATED, EventTypes.CATEGORY_UPDATED -> upsertCategory(envelope);
            case EventTypes.PRODUCT_CREATED -> upsertProduct(envelope);
            case EventTypes.PRODUCT_PRICE_CHANGED -> changePrice(envelope);
            case EventTypes.PRODUCT_RESTOCKED -> changeStock(envelope);
            case EventTypes.PRODUCT_STATE_CHANGED -> changeState(envelope);
            case EventTypes.STOCK_RESERVED -> reserve(envelope);
            case EventTypes.STOCK_RELEASED -> release(envelope);
            case EventTypes.STOCK_DEDUCTED -> deduct(envelope);
            default -> log.debug("Ignoring inventory event '{}'", envelope.eventType());
        }
    }

    private void upsertCategory(EventEnvelope e) {
        CategoryView view = categories.findById(e.aggregateId()).orElseGet(CategoryView::new);
        view.setId(e.aggregateId());
        view.setName(e.text("name"));
        view.setDescription(e.text("description"));
        categories.save(view);

        // Denormalised copy: a rename must ripple into every product row that shows it.
        products.findByCategoryId(view.getId()).forEach(p -> {
            p.setCategoryName(view.getName());
            products.save(p);
        });
    }

    private void upsertProduct(EventEnvelope e) {
        ProductView view = products.findById(e.aggregateId()).orElseGet(ProductView::new);
        view.setId(e.aggregateId());
        view.setName(e.text("name"));
        view.setCategoryId(e.text("categoryId"));
        view.setPrice(decimal(e, "price"));
        view.setQuantityInStock(e.integer("quantityInStock", 0));
        view.setState(e.text("state"));
        view.setReservedQuantity(reservations.totalReservedFor(view.getId()));
        categories.findById(view.getCategoryId())
                .ifPresent(c -> view.setCategoryName(c.getName()));
        touch(view);
        products.save(view);
        log.info("Projected ProductCreated for {}", e.aggregateId());
    }

    private void changePrice(EventEnvelope e) {
        products.findById(e.aggregateId()).ifPresent(p -> {
            p.setPrice(decimal(e, "price"));
            touch(p);
            products.save(p);
        });
    }

    private void changeStock(EventEnvelope e) {
        products.findById(e.aggregateId()).ifPresent(p -> {
            p.setQuantityInStock(e.integer("quantityInStock", p.getQuantityInStock()));
            if (p.getQuantityInStock() > 0 && "OUT_OF_STOCK".equals(p.getState())) {
                p.setState("AVAILABLE");
            }
            touch(p);
            products.save(p);
        });
    }

    private void changeState(EventEnvelope e) {
        products.findById(e.aggregateId()).ifPresent(p -> {
            p.setState(e.text("state"));
            touch(p);
            products.save(p);
        });
    }

    private void reserve(EventEnvelope e) {
        String orderId = e.text("orderId");
        String productId = e.aggregateId();
        StockReservationView hold = reservations
                .findById(StockReservationView.key(orderId, productId))
                .orElseGet(StockReservationView::new);

        // Full replacement, not +=: the command already carries the cumulative quantity the
        // order holds, so adding would double-count a redelivered event.
        hold.setId(StockReservationView.key(orderId, productId));
        hold.setOrderId(orderId);
        hold.setProductId(productId);
        hold.setQuantity(e.integer("quantity", 0));
        reservations.save(hold);

        refreshReserved(productId);
    }

    private void release(EventEnvelope e) {
        String orderId = e.text("orderId");
        String productId = e.aggregateId();
        reservations.findById(StockReservationView.key(orderId, productId))
                .ifPresent(reservations::delete);
        products.findById(productId).ifPresent(p -> {
            p.setQuantityInStock(e.integer("quantityInStock", p.getQuantityInStock()));
            touch(p);
            products.save(p);
        });
        refreshReserved(productId);
    }

    private void deduct(EventEnvelope e) {
        String orderId = e.text("orderId");
        String productId = e.aggregateId();
        reservations.findById(StockReservationView.key(orderId, productId))
                .ifPresent(reservations::delete);
        products.findById(productId).ifPresent(p -> {
            p.setQuantityInStock(e.integer("quantityInStock", p.getQuantityInStock()));
            if (p.getQuantityInStock() <= 0) {
                p.setState("OUT_OF_STOCK");
            }
            touch(p);
            products.save(p);
        });
        refreshReserved(productId);
    }

    private void refreshReserved(String productId) {
        products.findById(productId).ifPresent(p -> {
            p.setReservedQuantity(reservations.totalReservedFor(productId));
            products.save(p);
        });
    }

    private BigDecimal decimal(EventEnvelope e, String field) {
        double raw = e.decimal(field, 0d);
        return BigDecimal.valueOf(raw);
    }

    private void touch(ProductView view) {
        view.setUpdatedAt(Instant.now());
    }
}
