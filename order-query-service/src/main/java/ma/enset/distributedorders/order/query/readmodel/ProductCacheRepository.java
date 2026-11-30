package ma.enset.distributedorders.order.query.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductCacheRepository extends JpaRepository<ProductCacheView, String> {
}
