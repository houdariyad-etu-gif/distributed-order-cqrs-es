package ma.enset.distributedorders.order.query.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface OrderLineViewRepository extends JpaRepository<OrderLineView, String> {

    List<OrderLineView> findByOrderId(String orderId);

    List<OrderLineView> findByOrderIdIn(List<String> orderIds);

    List<OrderLineView> findByProductId(String productId);

    /**
     * Lines are deleted and re-inserted on every OrderPlaced rather than merged. Combined with
     * the deterministic composite key, that makes replaying the same event a no-op.
     */
    @Modifying
    @Query("delete from OrderLineView l where l.orderId = :orderId")
    int deleteAllForOrder(@Param("orderId") String orderId);

    @Modifying
    @Query("update OrderLineView l set l.productName = :name where l.productId = :productId")
    int renameProduct(@Param("productId") String productId, @Param("name") String name);
}
