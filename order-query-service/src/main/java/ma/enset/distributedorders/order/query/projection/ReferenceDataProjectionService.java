package ma.enset.distributedorders.order.query.projection;

import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.event.EventTypes;
import ma.enset.distributedorders.common.event.PayloadFields;
import ma.enset.distributedorders.order.query.readmodel.CustomerCacheRepository;
import ma.enset.distributedorders.order.query.readmodel.CustomerCacheView;
import ma.enset.distributedorders.order.query.readmodel.OrderLineViewRepository;
import ma.enset.distributedorders.order.query.readmodel.OrderViewRepository;
import ma.enset.distributedorders.order.query.readmodel.ProductCacheRepository;
import ma.enset.distributedorders.order.query.readmodel.ProductCacheView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Keeps the order service's local copies of customer and product labels current.
 *
 * <p>Two extra subscriptions for one benefit: the order page renders without reaching Customer-
 * or Inventory-Service. The caches are projections of the same event log the order projection
 * consumes, so they converge rather than drift, and a rename that arrives after an order was
 * placed is back-filled by the update queries below.
 */
@Service
public class ReferenceDataProjectionService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDataProjectionService.class);

    private final CustomerCacheRepository customers;
    private final ProductCacheRepository products;
    private final OrderViewRepository orders;
    private final OrderLineViewRepository orderLines;

    public ReferenceDataProjectionService(CustomerCacheRepository customers,
                                          ProductCacheRepository products,
                                          OrderViewRepository orders,
                                          OrderLineViewRepository orderLines) {
        this.customers = customers;
        this.products = products;
        this.orders = orders;
        this.orderLines = orderLines;
    }

    @Transactional
    public void applyCustomer(EventEnvelope e) {
        switch (e.eventType()) {
            case EventTypes.CUSTOMER_CREATED -> {
                writeCustomer(e.aggregateId(), e.text("fullName"), e.text("email"), e.text("phone"));
                backfillCustomerName(e.aggregateId(), e.text("fullName"));
            }
            case EventTypes.CUSTOMER_EMAIL_UPDATED -> patchCustomer(e.aggregateId(), e.text("email"), null);
            case EventTypes.CUSTOMER_PHONE_UPDATED -> patchCustomer(e.aggregateId(), null, e.text("phone"));
            default -> log.debug("Ignoring customer event '{}'", e.eventType());
        }
    }

    @Transactional
    public void applyInventory(EventEnvelope e) {
        switch (e.eventType()) {
            case EventTypes.PRODUCT_CREATED -> {
                BigDecimal price = PayloadFields.money(e.payloadOrEmpty(), "price");
                writeProduct(e.aggregateId(), e.text("name"), price);
                backfillProductName(e.aggregateId(), e.text("name"));
            }
            case EventTypes.PRODUCT_PRICE_CHANGED ->
                    patchProduct(e.aggregateId(), PayloadFields.money(e.payloadOrEmpty(), "price"));
            default -> log.debug("Ignoring inventory event '{}'", e.eventType());
        }
    }

    private void writeCustomer(String id, String fullName, String email, String phone) {
        CustomerCacheView view = customers.findById(id).orElseGet(CustomerCacheView::new);
        view.setId(id);
        view.setName(fullName);
        view.setEmail(email);
        view.setPhone(phone);
        customers.save(view);
    }

    private void patchCustomer(String id, String email, String phone) {
        customers.findById(id).ifPresent(c -> {
            if (email != null) c.setEmail(email);
            if (phone != null) c.setPhone(phone);
            customers.save(c);
        });
    }

    private void backfillCustomerName(String id, String fullName) {
        if (fullName == null || fullName.isBlank()) return;
        int updated = orders.renameCustomer(id, fullName);
        if (updated > 0) log.info("Renamed customer {} on {} stored order(s)", id, updated);
    }

    private void writeProduct(String id, String name, BigDecimal price) {
        ProductCacheView view = products.findById(id).orElseGet(ProductCacheView::new);
        view.setId(id);
        view.setName(name);
        view.setPrice(price);
        products.save(view);
    }

    private void patchProduct(String id, BigDecimal price) {
        products.findById(id).ifPresent(p -> {
            p.setPrice(price);
            products.save(p);
        });
    }

    private void backfillProductName(String id, String name) {
        if (name == null || name.isBlank()) return;
        int updated = orderLines.renameProduct(id, name);
        if (updated > 0) log.info("Renamed product {} on {} stored order line(s)", id, updated);
    }
}
