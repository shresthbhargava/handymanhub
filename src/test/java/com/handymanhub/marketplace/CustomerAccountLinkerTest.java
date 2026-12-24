package com.handymanhub.marketplace;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.service.CustomerAccountLinker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomerAccountLinkerTest {

    @Mock CustomerRepository customerRepository;

    User user;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setName("Priya");
        user.setEmail("priya@example.com");
        user.setRole(User.Role.CUSTOMER);
    }

    @Test
    void createsCustomerWhenNoneExistsForTheEmail() {
        when(customerRepository.findByEmail("priya@example.com")).thenReturn(Optional.empty());
        when(customerRepository.save(any(Customer.class))).thenAnswer(inv -> {
            Customer c = inv.getArgument(0);
            c.setId(7L);
            return c;
        });

        Long id = new CustomerAccountLinker(customerRepository).linkCustomer(user);

        assertEquals(7L, id);
        verify(customerRepository).save(argThat(c ->
                "priya@example.com".equals(c.getEmail()) && "Priya".equals(c.getName())));
    }

    @Test
    void reusesTheExistingCustomer() {
        Customer existing = new Customer();
        existing.setId(42L);
        when(customerRepository.findByEmail("priya@example.com")).thenReturn(Optional.of(existing));

        Long id = new CustomerAccountLinker(customerRepository).linkCustomer(user);

        assertEquals(42L, id);
        verify(customerRepository, never()).save(any());
    }
}
