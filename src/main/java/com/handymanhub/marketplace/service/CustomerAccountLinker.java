package com.handymanhub.marketplace.service;

import com.handymanhub.identity.CustomerLinker;
import com.handymanhub.identity.User;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.repository.CustomerRepository;
import org.springframework.stereotype.Service;

/** Links a login to its customer record by email, creating the record on first use. */
@Service
public class CustomerAccountLinker implements CustomerLinker {

    private final CustomerRepository customerRepository;

    public CustomerAccountLinker(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Override
    public Long linkCustomer(User user) {
        // Phone-only accounts have no email to link by, and findByEmail(null)
        // would match a customer row without one.
        if (user.getEmail() == null) {
            return null;
        }
        return customerRepository.findByEmail(user.getEmail())
                .map(Customer::getId)
                .orElseGet(() -> {
                    Customer c = new Customer();
                    c.setName(user.getName());
                    c.setEmail(user.getEmail());
                    return customerRepository.save(c).getId();
                });
    }

    @Override
    public void renameCustomer(User user) {
        if (user.getEmail() == null) {
            return;
        }
        customerRepository.findByEmail(user.getEmail()).ifPresent(customer -> {
            customer.setName(user.getName());
            customerRepository.save(customer);
        });
    }
}
