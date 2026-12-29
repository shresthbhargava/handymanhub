package com.handymanhub.marketplace.config;

import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

// Off on the pilot server (the pilot profile, application-pilot.yml): once db/pilot/afterMigrate.sql
// has removed the V7 demo rows, the tables can be empty, and real participants
// must never share the database with demo customers and workers.
@Configuration
@ConditionalOnProperty(name = "app.seed.demo-data", havingValue = "true", matchIfMissing = true)
public class DataInitializer {

    @Bean
    public CommandLineRunner seedData(
            CustomerRepository customerRepo,
            WorkerRepository workerRepo,
            SkillRepository skillRepo) {
        return args -> {
            // Logins (including the admin) are seeded by identity's AdminAccountSeeder.
            // Demo data goes into an empty marketplace only, on first start. Once
            // there are customers or workers, nothing is seeded again, so demo rows
            // an admin deleted stay deleted. With Flyway enabled, V7 has already
            // inserted skills, workers and customers, so this does nothing.
            if (customerRepo.count() > 0 || workerRepo.count() > 0) {
                return;
            }

            if (customerRepo.count() == 0) {
                Customer customer = new Customer();
                customer.setName("Demo Customer");
                customer.setEmail("demo.customer@example.com");
                customer.setPhone("9876501234");
                customer.setPincode("462001");
                customer.setAddress("123 Main Street, Bhopal");
                customerRepo.save(customer);
            }

            if (skillRepo.count() == 0) {
                String[][] skills = {
                    {"Plumbing", "Plumbing", "Pipe fitting, leakage repair, bathroom installations"},
                    {"Electrician", "Electrical", "Wiring, switchboard repair, appliance installation"},
                    {"Carpentry", "Civil", "Furniture repair, door/window fitting, woodwork"},
                    {"Painting", "Domestic", "Wall painting, waterproofing, interior design"}
                };
                for (String[] s : skills) {
                    Skill skill = new Skill();
                    skill.setName(s[0]);
                    skill.setCategory(s[1]);
                    skill.setDescription(s[2]);
                    skillRepo.save(skill);
                }
            }

            if (workerRepo.count() == 0) {
                String[][] workers = {
                    {"Ramu Kumar", "9876501234", "462001", "500"},
                    {"Suresh Yadav", "9876501235", "462001", "600"},
                    {"Amit Sharma", "9876501236", "462002", "450"}
                };
                for (String[] w : workers) {
                    Worker worker = new Worker();
                    worker.setName(w[0]);
                    worker.setPhone(w[1]);
                    worker.setPincode(w[2]);
                    worker.setDailyRate(new BigDecimal(w[3]));
                    worker.setAvailable(true);
                    workerRepo.save(worker);
                }
            }
        };
    }
}
