package ma.enset.distributedorders.order.query.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerCacheRepository extends JpaRepository<CustomerCacheView, String> {
}
