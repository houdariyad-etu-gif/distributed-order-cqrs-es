package ma.enset.distributedorders.customer.query.readmodel;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CustomerViewRepository extends JpaRepository<CustomerView, String> {

    Page<CustomerView> findByActiveTrue(Pageable pageable);

    /** Count projection instead of a materialised list: the endpoint only needs the number. */
    long countByActiveTrue();

    @Query("""
            select c from CustomerView c
            where c.active = :active
              and (:q is null
                   or lower(c.fullName) like lower(concat('%', :q, '%'))
                   or lower(c.email)    like lower(concat('%', :q, '%')))
            """)
    Page<CustomerView> search(@Param("q") String query, @Param("active") boolean active, Pageable pageable);

    boolean existsByEmailIgnoreCase(String email);

    List<CustomerView> findByActiveTrueOrderByCreatedAtDesc();
}
