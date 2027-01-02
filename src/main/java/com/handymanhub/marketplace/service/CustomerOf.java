package com.handymanhub.marketplace.service;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.repository.CustomerRepository;
import org.springframework.security.access.AccessDeniedException;

/** The customer record of a login, matched by email as {@link Ownership} does; a 403 without one. */
final class CustomerOf {

    private CustomerOf() {}

    static Customer of(CustomerRepository customers, User actor) {
        if (actor == null || actor.getRole() != User.Role.CUSTOMER || actor.getEmail() == null) {
            throw new AccessDeniedException("Only a customer");
        }
        return customers.findByEmail(actor.getEmail())
                .orElseThrow(() -> new AccessDeniedException("No customer record"));
    }

    static Long id(CustomerRepository customers, User actor) {
        return of(customers, actor).getId();
    }
}
