package ma.enset.distributedorders.customer.query.web;

import ma.enset.distributedorders.customer.query.readmodel.CustomerView;
import ma.enset.distributedorders.customer.query.readmodel.CustomerViewRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * All reads go through here. The endpoint set mirrors what the SPA needs, not the aggregate:
 * that freedom is the payoff of CQRS - a read model can grow a new query without touching
 * a single line of command-side code.
 */
@RestController
@RequestMapping("/api/customers")
public class CustomerQueryController {

    private final CustomerViewRepository repository;

    public CustomerQueryController(CustomerViewRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public Page<CustomerView> list(@RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") int size,
                                   @RequestParam(defaultValue = "createdAt") String sortBy,
                                   @RequestParam(defaultValue = "true") boolean onlyActive) {
        Pageable pageable = PageRequest.of(
                Math.max(0, page), Math.min(size, 200), Sort.by(Sort.Direction.DESC, sortBy));
        return onlyActive ? repository.findByActiveTrue(pageable) : repository.findAll(pageable);
    }

    @GetMapping("/search")
    public Page<CustomerView> search(@RequestParam(required = false) String q,
                                     @RequestParam(defaultValue = "true") boolean onlyActive,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        return repository.search(blankToNull(q), onlyActive,
                PageRequest.of(page, Math.min(size, 200)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> byId(@PathVariable String id) {
        return repository.findById(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                // 404 rather than an empty body: the SPA distinguishes "deleted" from
                // "projection has not caught up yet" by this status.
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "customer_not_found", "id", id)));
    }

    @GetMapping("/count")
    public Map<String, Object> count() {
        return Map.of("total", repository.count(), "active", repository.countByActiveTrue());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
