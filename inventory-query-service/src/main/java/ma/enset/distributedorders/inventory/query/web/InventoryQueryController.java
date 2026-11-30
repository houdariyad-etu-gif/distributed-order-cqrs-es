package ma.enset.distributedorders.inventory.query.web;

import ma.enset.distributedorders.inventory.query.readmodel.CategoryView;
import ma.enset.distributedorders.inventory.query.readmodel.CategoryViewRepository;
import ma.enset.distributedorders.inventory.query.readmodel.ProductView;
import ma.enset.distributedorders.inventory.query.readmodel.ProductViewRepository;
import ma.enset.distributedorders.inventory.query.readmodel.StockReservationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class InventoryQueryController {

    private final ProductViewRepository products;
    private final CategoryViewRepository categories;
    private final StockReservationRepository reservations;

    public InventoryQueryController(ProductViewRepository products,
                                    CategoryViewRepository categories,
                                    StockReservationRepository reservations) {
        this.products = products;
        this.categories = categories;
        this.reservations = reservations;
    }

    @GetMapping("/products")
    public Page<ProductView> list(@RequestParam(required = false) String q,
                                  @RequestParam(required = false) String categoryId,
                                  @RequestParam(required = false) String state,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return products.filter(blankToNull(q), blankToNull(categoryId), blankToNull(state),
                PageRequest.of(page, Math.min(size, 200), Sort.by(Sort.Direction.ASC, "name")));
    }

    @GetMapping("/products/sellable")
    public List<ProductView> sellable() {
        return products.findSellable();
    }

    @GetMapping("/products/{id}")
    public ResponseEntity<?> byId(@PathVariable String id) {
        return products.findById(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/products/{id}/reservations")
    public List<?> holds(@PathVariable String id) {
        return reservations.findByProductId(id);
    }

    @GetMapping("/categories")
    public List<CategoryView> categories() {
        return categories.findAll();
    }

    @GetMapping("/inventory/summary")
    public Map<String, Object> summary() {
        List<ProductView> all = products.findAll();
        long outOfStock = all.stream().filter(p -> "OUT_OF_STOCK".equals(p.getState())).count();
        return Map.of(
                "products", all.size(),
                "categories", categories.count(),
                "outOfStock", outOfStock,
                "totalUnits", all.stream().mapToInt(ProductView::getQuantityInStock).sum());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
