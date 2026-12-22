package com.agenda_api.customer;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** O isolamento por estabelecimento é feito pelo RLS do banco: toda consulta já vem filtrada. */
public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByPhone(String phone);

    @Query("""
            select c from Customer c
            where lower(c.name) like lower(concat('%', :term, '%')) or c.phone like concat('%', :term, '%')
            order by c.name
            """)
    List<Customer> search(@Param("term") String term, Pageable pageable);

    /** Clientes que já têm (ou tiveram) atendimento com o profissional. */
    @Query("""
            select c from Customer c
            where c.id in (select a.customerId from Appointment a where a.professionalId = :professionalId)
              and (lower(c.name) like lower(concat('%', :term, '%')) or c.phone like concat('%', :term, '%'))
            order by c.name
            """)
    List<Customer> searchForProfessional(@Param("term") String term, @Param("professionalId") UUID professionalId,
                                         Pageable pageable);
}
