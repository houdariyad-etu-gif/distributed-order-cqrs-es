package ma.enset.distributedorders.inventory.query.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StockReservationRepository extends JpaRepository<StockReservationView, String> {

    List<StockReservationView> findByProductId(String productId);

    List<StockReservationView> findByOrderId(String orderId);

    @Query("select coalesce(sum(r.quantity), 0) from StockReservationView r where r.productId = :productId")
    int totalReservedFor(@Param("productId") String productId);
}
