package ma.enset.distributedorders.inventory.query.readmodel;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductViewRepository extends JpaRepository<ProductView, String> {

    Page<ProductView> findByCategoryId(String categoryId, Pageable pageable);

    List<ProductView> findByCategoryId(String categoryId);

    Page<ProductView> findByState(String state, Pageable pageable);

    @Query("""
            select p from ProductView p
            where (:categoryId is null or p.categoryId = :categoryId)
              and (:state is null or p.state = :state)
              and (:q is null or lower(p.name) like lower(concat('%', :q, '%')))
            """)
    Page<ProductView> filter(@Param("q") String query,
                             @Param("categoryId") String categoryId,
                             @Param("state") String state,
                             Pageable pageable);

    @Query("select p from ProductView p where p.state = 'AVAILABLE' and p.quantityInStock > 0")
    List<ProductView> findSellable();
}
