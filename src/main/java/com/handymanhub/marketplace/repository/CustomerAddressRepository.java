package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.CustomerAddress;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerAddressRepository extends JpaRepository<CustomerAddress, Long> {

    /** The customer's addresses, the first saved first. */
    List<CustomerAddress> findByCustomerIdOrderByIdAsc(Long customerId);

    long countByCustomerId(Long customerId);

    Optional<CustomerAddress> findByIdAndCustomerId(Long id, Long customerId);
}
