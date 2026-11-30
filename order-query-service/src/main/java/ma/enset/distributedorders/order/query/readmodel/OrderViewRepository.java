package ma.enset.distributedorders.order.query.readmodel;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderViewRepository extends JpaRepository<OrderView, String> {

    List<OrderView> findByCustomerId(String customerId);

    Page<OrderView> findByStatus(String status, Pageable pageable);

    @Query("""
            select o from OrderView o
            where (:customerId is null or o.customerId = :customerId)
              and (:status is null or o.status = :status)
              and (:from is null or o.orderDate >= :from)
              and (:q is null or lower(o.id) like lower(concat('%', :q, '%'))
                             or lower(o.customerName) like lower(concat('%', :q, '%')))
            """)
    Page<OrderView> filter(@Param("q") String query,
                           @Param("customerId") String customerId,
                           @Param("status") String status,
                           @Param("from") LocalDateTime from,
                           Pageable pageable);

    @Query("select coalesce(sum(o.totalAmount), 0) from OrderView o where o.status = :status")
    java.math.BigDecimal sumByStatus(@Param("status") String status);

    @Query("select o.status, count(o) from OrderView o group by o.status")
    List<Object[]> countGroupedByStatus();

    /** Bulk rename instead of ripples: a customer rename touches few rows but must stay one query. */
    @Modifying
    @Query("update OrderView o set o.customerName = :name where o.customerId = :customerId")
    int renameCustomer(@Param("customerId") String customerId, @Param("name") String name);
}
