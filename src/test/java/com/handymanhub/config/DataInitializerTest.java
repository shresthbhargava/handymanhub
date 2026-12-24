package com.handymanhub.config;

import com.handymanhub.marketplace.config.DataInitializer;

import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;


import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataInitializerTest {

    @Mock CustomerRepository customerRepo;
    @Mock WorkerRepository workerRepo;
    @Mock SkillRepository skillRepo;

    private void runSeeder() throws Exception {
        new DataInitializer().seedData(customerRepo, workerRepo, skillRepo).run();
    }

    // With Flyway enabled, V7 already seeds skills/workers/customers but no users.
    // Re-inserting them hit the unique key on skills.name and crashed startup.
    @Test
    void doesNotReseedTablesThatFlywayAlreadyPopulated() throws Exception {
        lenient().when(skillRepo.count()).thenReturn(5L);
        lenient().when(workerRepo.count()).thenReturn(3L);
        when(customerRepo.count()).thenReturn(2L);

        runSeeder();

        verify(skillRepo, never()).save(any());
        verify(workerRepo, never()).save(any());
        verify(customerRepo, never()).save(any());
    }

    // Seeding is a first-start step. Before the module split it was gated on the
    // users table, so data an admin deleted stayed deleted; it must still.
    @Test
    void doesNotBringBackDemoWorkersAnAdminDeleted() throws Exception {
        lenient().when(skillRepo.count()).thenReturn(5L);
        lenient().when(workerRepo.count()).thenReturn(0L);
        when(customerRepo.count()).thenReturn(2L);

        runSeeder();

        verify(workerRepo, never()).save(any());
        verify(skillRepo, never()).save(any());
    }

    @Test
    void demoCustomerDoesNotUseARealEmail() throws Exception {
        lenient().when(skillRepo.count()).thenReturn(5L);
        runSeeder();   // an empty marketplace, so the demo customer is seeded
        ArgumentCaptor<Customer> c = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepo).save(c.capture());
        assertEquals("demo.customer@example.com", c.getValue().getEmail());
    }
}
