package com.handymanhub.marketplace;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.service.CustomerAccountLinker;
import com.handymanhub.marketplace.service.Ownership;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

// Staff who log in by phone have no email. A missing email must match nothing.
class PhoneOnlyAccountOwnershipTest {

    private final User phoneOnly = User.builder().name("Ravi").role(User.Role.WORKER).build();

    @Test
    void aMissingEmailOwnsNothing() {
        assertFalse(Ownership.owns(phoneOnly, new Customer()));
        assertFalse(Ownership.owns(phoneOnly, Customer.builder().email("a@example.com").build()));
    }

    // findByEmail(null) would mean "email IS NULL" and hand over someone's record.
    @Test
    void aMissingEmailIsNeverLinkedToACustomer() {
        CustomerRepository customers = mock(CustomerRepository.class);

        assertNull(new CustomerAccountLinker(customers).linkCustomer(phoneOnly));

        verifyNoInteractions(customers);
    }
}
