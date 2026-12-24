# HunarSetu Phase 0 (Foundation) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the hardened HandymanHub service into the foundation HunarSetu is built on: Flyway on every profile, enforced module boundaries, the new roles, the pilot trade catalogue, and worker/mentor profiles linked to logins by foreign key.

**Architecture:** A modular monolith (spec §3, approach A). Top-level packages under `com.handymanhub` become Spring Modulith modules: `shared`, `identity`, `marketplace` and `catalogue`. A test enforces that modules use only each other's root-package types, with no cycles. Modules reference each other's data by ID, and the foreign keys are enforced in the database.

**Tech Stack:** Java 17, Spring Boot 3.3.6, Spring Security + JJWT 0.12.7, Spring Data JPA, Flyway, MySQL 8.4 (H2 in MySQL mode for the fast suite and the demo profile), Spring Modulith 1.2.13, JUnit 5, Mockito, MockMvc, TestRestTemplate.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md` (Phase 0 row of §8; §2, §4.1, §4.2, §7.3)

## Before starting

1. **Task 1 lands on PR #1** (branch `claude/peaceful-darwin-1cflbb`) before that PR merges. It is a security fix of the same kind PR #1 makes.
2. **The owner merges PR #1.** Then restart the branch from the new `main`, and Tasks 2–6 become a new PR.
3. **Owner action before deploying Task 2:** the Railway MySQL database was created by Hibernate (`ddl-auto: update`) and has no Flyway history, so Flyway will refuse to start on it. That is correct (see Review Focus 1). The data there is demo data, so drop and recreate the database. Don't baseline it, because the Hibernate-built schema is not the Flyway schema.

## Deviations from the spec (decided while planning)

- **The 15-minute access token moves to Phase 1.** The frontend (`origin/frontend`, `src/api/client.js` and `src/context/AuthContext.jsx`) never calls `/auth/refresh` and keeps the token only in memory. A 15-minute token would log every user out after 15 minutes. Phase 1 builds the worker PWA with refresh-on-401 and shortens the token at the same time.
- **No package rename to `com.hunarsetu`.** The repo, artifact and deployments are all named HandymanHub. Renaming only the packages adds churn and no clarity. It's for the owner to revisit if the repo itself is renamed.
- **No empty packages for Phase 1 modules** (evidence, assessment, scoring, pilot, passport, audit). Each module is created by the task that first puts code in it.

## Global Constraints

- Java 17; Spring Boot 3.3.6; no Boot upgrade in this phase.
- Flyway is forward-only: never edit V1–V15. New migrations start at **V16**.
- Every migration must run on **both** MySQL 8.4 and H2 `MODE=MySQL`, because both CI jobs and the demo profile run them.
- New tables: `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci`, matching V11.
- Constructor injection; readable if/else over clever one-liners; follow the existing package layout inside each module (`model`, `repository`, `service`, `controller`, `dto`).
- Errors go through the existing `GlobalExceptionHandler` JSON shape. Denials throw `AccessDeniedException` (403), not-found throws `ResourceNotFoundException` (404), and bad input throws `IllegalArgumentException` (400).
- Every new endpoint gets MockMvc authorization tests, plus at least one real-HTTP test (`TestRestTemplate`).
- Full suite green on both `./mvnw -B test` (H2) and the MySQL CI job before every commit that touches migrations.
- Commit messages end with the session's `Co-Authored-By` / `Claude-Session` trailers. No model names in code or commits.

## Review Focus

1. **Deploying onto the existing Railway database, which Hibernate built and which has no Flyway history:** startup must fail loudly, never silently baseline. → Task 2, `flywayRefusesANonEmptySchemaWithoutHistory`.
2. **A WORKER, MENTOR or ASSESSOR calling customer or admin endpoints** (book, review, `/admin/**`): must get a 403 JSON response, not a 500 or a success. → Task 4, `nonCustomerRolesAreForbiddenFromCustomerAndAdminActions`.
3. **Linking the same login or the same worker listing twice:** must return a clear 400, not a 500 from a unique-key violation. → Task 6, `linkingAUserOrWorkerTwiceIsRejected`.
4. **Hindi task names:** must round-trip through MySQL `utf8mb4` byte for byte, not as `????`. → Task 5, `hindiNamesRoundTrip`, runs in the MySQL CI job.
5. **An unknown trade code in the URL:** must return a 404 JSON response, not a 500 or an empty 200. → Task 5, `unknownTradeIs404`.

---

### Task 1: Stop seeding a customer login with a real email and a hardcoded password

`DataInitializer` creates the user `shresthb@gmail.com` / `shresth123` on every new database. The repo is public, so that is a known login on every deployment, and it carries the owner's real email.

**Files:**
- Modify: `src/main/java/com/handymanhub/config/DataInitializer.java`
- Test: `src/test/java/com/handymanhub/config/DataInitializerTest.java`

**Interfaces:**
- Consumes: none
- Produces: no change to the seeder's signature. The seeder creates no `User` except the env-configured admin. The demo `Customer` row (marketplace data, no login) gets a placeholder email instead of the real one.

- [ ] **Step 1: Write the failing tests**

```java
// savedUsers(adminEmail, adminPassword) is the file's existing helper: it runs the seeder and returns the saved users
@Test
void seedsNoUserExceptTheConfiguredAdmin() throws Exception {
    assertTrue(savedUsers("", "").isEmpty());
    assertEquals(List.of("admin@example.com"),
        savedUsers("admin@example.com", "S3cure-Admin!").stream().map(User::getEmail).toList());
}

@Test
void neverSeedsTheOldHardcodedCustomerPassword() throws Exception {
    savedUsers("admin@example.com", "S3cure-Admin!");
    verify(encoder, never()).encode("shresth123");
}

@Test
void demoCustomerDoesNotUseARealEmail() throws Exception {
    when(customerRepo.count()).thenReturn(0L);
    savedUsers("", "");
    ArgumentCaptor<Customer> c = ArgumentCaptor.forClass(Customer.class);
    verify(customerRepo).save(c.capture());
    assertEquals("demo.customer@example.com", c.getValue().getEmail());
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `./mvnw -B -q test -Dtest=DataInitializerTest`
Expected: 3 failures. The customer user is saved, `encode("shresth123")` is called, and the email is `shresthb@gmail.com`.

- [ ] **Step 3: Delete the `customerUser` block, and set the demo `Customer` email to `demo.customer@example.com`**

Keep the `userRepo.count() > 0` early return: it still stops the admin being reseeded.

- [ ] **Step 4: Run the full suite**

Run: `./mvnw -B -q test`
Expected: all tests pass. `AuthServiceTest` keeps `"shresth123"` as a mock input; that's only a test string, not a seeded credential, so leave it.

- [ ] **Step 5: Commit and push to PR #1**

```bash
git add src/main/java/com/handymanhub/config/DataInitializer.java src/test/java/com/handymanhub/config/DataInitializerTest.java
git commit -m "security: stop seeding a customer login with a hardcoded password"
git push -u origin claude/peaceful-darwin-1cflbb
```

Tell the owner: any database that has already been seeded still contains that login. Delete it, or change its password.

---

### Task 2: Flyway and `ddl-auto: validate` on every profile

**Files:**
- Modify: `src/main/resources/application-prod.yml` (`spring.flyway.enabled: true`, `spring.jpa.hibernate.ddl-auto: validate`)
- Modify: `src/main/resources/application-railway.yml` (same two settings)
- Create: `src/test/java/com/handymanhub/config/DeployedProfilesUseFlywayTest.java`
- Create: `src/test/java/com/handymanhub/integration/FlywayOnH2IntegrationTest.java`
- Modify: `README.md` (remove the "deployed profiles skip Flyway" limitation; add the Railway recreate note)

**Interfaces:**
- Consumes: none
- Produces: every profile builds its schema with Flyway. Later tasks only add migrations.

- [ ] **Step 1: Write the failing tests**

`DeployedProfilesUseFlywayTest` reads each file with `YamlPropertiesFactoryBean`, which flattens keys to `a.b.c`, as `JwtUtilTest`'s YAML guard already does:

```java
@ParameterizedTest
@ValueSource(strings = {"application.yml", "application-prod.yml", "application-railway.yml"})
void profileUsesFlywayAndValidatesTheSchema(String file) {
    Properties p = load(file);   // YamlPropertiesFactoryBean over new ClassPathResource(file)
    assertEquals("true", p.getProperty("spring.flyway.enabled"), file);
    assertEquals("validate", p.getProperty("spring.jpa.hibernate.ddl-auto"), file);
}
```

`FlywayOnH2IntegrationTest` extends `AbstractIntegrationTest` with `@TestPropertySource(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})`:

```java
@Autowired Flyway flyway;

@Test
void allMigrationsApplyOnH2AndMatchTheEntities() {
    // context start = migrate + Hibernate validate; reaching here means both passed
    assertEquals("15", flyway.info().current().getVersion().getVersion());
}

@Test
void flywayRefusesANonEmptySchemaWithoutHistory() throws Exception {
    DataSource ds = new DriverManagerDataSource("jdbc:h2:mem:legacy_" + UUID.randomUUID() + ";MODE=MySQL", "sa", "");
    try (Connection c = ds.getConnection()) { c.createStatement().execute("CREATE TABLE workers (id BIGINT)"); }
    Flyway legacy = Flyway.configure().dataSource(ds).locations("classpath:db/migration").load();
    FlywayException e = assertThrows(FlywayException.class, legacy::migrate);
    assertTrue(e.getMessage().contains("non-empty schema"), e.getMessage());
}
```

The `"15"` assertion is deliberate. Task 5 and Task 6 bump it as they add migrations, so the test always names the latest version.

- [ ] **Step 2: Run them and see them fail**

Run: `./mvnw -B -q test -Dtest='DeployedProfilesUseFlywayTest,FlywayOnH2IntegrationTest'`
Expected: `profileUsesFlywayAndValidatesTheSchema` fails for `application-prod.yml` and `application-railway.yml`. The two H2 tests pass already: they pin existing behaviour, which was checked while planning.

- [ ] **Step 3: Change the two profile files**

- [ ] **Step 4: Run the full suite, then start the jar on the prod profile**

Run: `./mvnw -B -q test`, then `JWT_SECRET=$(openssl rand -hex 32) java -jar target/*.jar --spring.profiles.active=prod --server.port=18082`, and in another shell `curl -s localhost:18082/api/v1/skills`
Expected: tests pass; the log shows `Successfully applied 15 migrations`; curl returns the seeded skills JSON. Stop the jar.

- [ ] **Step 5: Update the README and commit**

```bash
git add src/main/resources/application-prod.yml src/main/resources/application-railway.yml src/test/java/com/handymanhub/config/DeployedProfilesUseFlywayTest.java src/test/java/com/handymanhub/integration/FlywayOnH2IntegrationTest.java README.md
git commit -m "fix: build the schema with Flyway on every profile"
```

---

### Task 3: Module boundaries, enforced by Spring Modulith

**Files:**
- Modify: `pom.xml`: import `org.springframework.modulith:spring-modulith-bom:1.2.13` in `<dependencyManagement>`; add `spring-modulith-starter-core` (compile) and `spring-modulith-starter-test` (test)
- Create: `src/test/java/com/handymanhub/ModularityTest.java`
- Move: every class in `src/main/java/com/handymanhub/` per the table below (`git mv`, then rewrite the `package` and `import com.handymanhub.…` lines in main **and** test sources)
- Create: `src/main/java/com/handymanhub/identity/CustomerLinker.java`, `identity/UserDirectory.java`, `identity/config/AdminAccountSeeder.java`, `marketplace/service/CustomerAccountLinker.java`
- Modify: `identity/service/AuthService.java`, `marketplace/service/AdminService.java`, `marketplace/config/DataInitializer.java`, `config/DataInitializerTest.java` (split the admin tests into `AdminAccountSeederTest`)

Test classes keep their current locations; only their imports change.

| From | To |
|---|---|
| `exception/ResourceNotFoundException` | `shared/ResourceNotFoundException` (module API) |
| `exception/GlobalExceptionHandler`, `filter/CorrelationIdFilter`, `config/HealthController`, `actuator/ApiHealthIndicator` | `shared/web/` |
| `config/CorsConfig`, `OpenApiConfig` | `shared/config/` |
| `model/User` | `identity/User` (module API) |
| `model/RefreshToken` | `identity/model/` |
| `repository/UserRepository`, `repository/RefreshTokenRepository` | `identity/repository/` |
| `service/AuthService`, `service/RefreshTokenService` | `identity/service/` |
| `controller/AuthController` | `identity/controller/` |
| `dto/request/{Login,Register,RefreshToken}RequestDto`, `dto/response/AuthResponseDto` | `identity/dto/request/`, `identity/dto/response/` |
| `security/{JwtFilter,JwtService,JwtUtil,RateLimitFilter,SecurityConfig}` | `identity/security/` |
| `security/Ownership` | `marketplace/service/Ownership` |
| `config/DataInitializer` | `marketplace/config/` |
| every other `model`, `repository`, `service`, `controller`, `dto` class | same sub-package under `marketplace/` |

**Interfaces:**
- Consumes: none
- Produces:
  - `com.handymanhub.identity.User` (unchanged class, new package)
  - `com.handymanhub.identity.CustomerLinker`, an interface: `Long linkCustomer(User user)`. It returns the customer ID for a CUSTOMER login, creating the row on first use. The current `AuthService.getOrCreateCustomer` logic moves into `marketplace.service.CustomerAccountLinker implements CustomerLinker`.
  - `com.handymanhub.identity.UserDirectory`, a `@Service`: `Page<User> findAll(Pageable pageable)`. `AdminService` uses it instead of `UserRepository`.
  - `com.handymanhub.shared.ResourceNotFoundException` (unchanged, new package)
  - `ModularityTest`, which Task 5 extends

Why the port: today `AuthService` (identity) calls `CustomerRepository` (marketplace), and marketplace uses `User` (identity), which is a cycle. Identity now defines what it needs (`CustomerLinker`) and marketplace provides it. This is dependency inversion, and it's the reason Modulith can verify the module graph at all.

- [ ] **Step 1: Write the failing test**

```java
class ModularityTest {
    static final ApplicationModules modules = ApplicationModules.of(HandymanHubApplication.class);

    @Test
    void modulesAreTheOnesTheDesignNames() {
        Set<String> names = modules.stream().map(ApplicationModule::getName).collect(Collectors.toSet());
        assertEquals(Set.of("shared", "identity", "marketplace"), names);
    }

    @Test
    void moduleBoundariesHold() {
        modules.verify();
    }

    @Test
    void writeModuleDiagrams() {
        new Documenter(modules).writeModulesAsPlantUml().writeIndividualModulesAsPlantUml();  // target/spring-modulith-docs
    }
}
```

- [ ] **Step 2: Run it and see it fail**

Run: `./mvnw -B -q test -Dtest=ModularityTest`
Expected: `modulesAreTheOnesTheDesignNames` fails, listing today's layer packages (`controller`, `service`, `model`, …) as modules.

- [ ] **Step 3: Move the classes per the table and fix the package and import lines.** Compile with `./mvnw -B -q compile` until it is clean.

- [ ] **Step 4: Add `CustomerLinker`, `CustomerAccountLinker`, `UserDirectory` and `AdminAccountSeeder`.** Then rewire `AuthService` and `AdminService`. `AdminAccountSeeder` is a `CommandLineRunner` that takes over the admin-from-env block (and its `userRepo.count() > 0` guard) from `DataInitializer`.

- [ ] **Step 5: Run the full suite**

Run: `./mvnw -B -q test`
Expected: every test that existed before passes, plus `ModularityTest`'s 3. If `verify()` reports a violation, fix the dependency. Don't mark a module `OPEN`, and don't add a `@NamedInterface` to hide it.

- [ ] **Step 6: Commit**

```bash
git add -A src pom.xml
git commit -m "refactor: split into shared, identity and marketplace modules verified by Spring Modulith"
```

---

### Task 4: WORKER, MENTOR and ASSESSOR roles

**Files:**
- Modify: `src/main/java/com/handymanhub/identity/User.java` (`enum Role { CUSTOMER, WORKER, MENTOR, ASSESSOR, ADMIN }`; `users.role` is already `VARCHAR(20)`, so no migration is needed)
- Modify: `src/main/java/com/handymanhub/identity/service/AuthService.java`
- Create: `src/test/java/com/handymanhub/integration/NonCustomerRolesIntegrationTest.java`

**Interfaces:**
- Consumes: `CustomerLinker.linkCustomer(User)` (Task 3)
- Produces: `AuthResponseDto.customerId` is `null` for any role other than CUSTOMER. `AuthService` calls `customerLinker.linkCustomer(user)` **only** when `user.getRole() == User.Role.CUSTOMER`. Today an ADMIN login creates a `customers` row; that stops too.

- [ ] **Step 1: Write the failing tests**

Create the users directly with `UserRepository` and `PasswordEncoder` (there's no provisioning endpoint until Phase 1), then log in through `/api/v1/auth/login`:

```java
@ParameterizedTest
@EnumSource(value = User.Role.class, names = {"WORKER", "MENTOR", "ASSESSOR"})
void nonCustomerLoginHasNoCustomerAndCreatesNone(User.Role role) {
    long before = customerRepository.count();
    AuthResponseDto auth = login(createUser(role));
    assertEquals(role.name(), auth.getRole());
    assertNull(auth.getCustomerId());
    assertEquals(before, customerRepository.count());
}

@ParameterizedTest
@EnumSource(value = User.Role.class, names = {"WORKER", "MENTOR", "ASSESSOR"})
void nonCustomerRolesAreForbiddenFromCustomerAndAdminActions(User.Role role) throws Exception {
    String token = login(createUser(role)).getToken();
    mockMvc.perform(post("/api/v1/bookings").header("Authorization", "Bearer " + token)
            .contentType(APPLICATION_JSON).content(validBookingJsonForCustomer(existingCustomerId)))
        .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/v1/admin/stats").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
}

@Test
void adminLoginNoLongerCreatesACustomer() { /* same as the first test, for ADMIN */ }
```

Add one `TestRestTemplate` case asserting a WORKER gets 403 (not 401) on `/api/v1/admin/stats` over real HTTP.

- [ ] **Step 2: Run them and see them fail**

Run: `./mvnw -B -q test -Dtest=NonCustomerRolesIntegrationTest`
Expected: compilation fails on `Role.WORKER`. After adding the enum values, the `customerId` and count assertions fail.

- [ ] **Step 3: Add the roles and the CUSTOMER-only linking in `AuthService`** (`register`, `login` and `refreshToken` all call one private helper)

- [ ] **Step 4: Run the full suite**

Run: `./mvnw -B -q test`
Expected: all pass. `AuthServiceTest.login_reusesExistingCustomer` keeps passing, because its user is a CUSTOMER.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/handymanhub/identity src/test/java/com/handymanhub
git commit -m "feat: add WORKER, MENTOR and ASSESSOR roles; only customers get a customer record"
```

---

### Task 5: Catalogue module: the pilot trade and its tasks

Pilot trade: **Electrician** (call: it's in the report's demo data and has safety-critical work). Tasks are the two from the report's Table 3. The Hindi names are a first draft for the pilot mentors to correct. Rubric content is written with the mentors in Phase 1, so `rubric_json` stays `NULL` here.

**Files:**
- Create: `src/main/resources/db/migration/V16__create_trades_and_tasks.sql`
- Create: `src/main/java/com/handymanhub/catalogue/TradeCatalogue.java` (module API), `catalogue/model/{Trade,Task}.java`, `catalogue/repository/{TradeRepository,TaskRepository}.java`, `catalogue/controller/TradeController.java`, `catalogue/dto/{TradeResponseDto,TaskResponseDto}.java`
- Modify: `identity/security/SecurityConfig.java` (`permitAll` for `GET /api/v1/trades/**`)
- Modify: `ModularityTest` (expected names gain `"catalogue"`), `FlywayOnH2IntegrationTest` (`"15"` → `"16"`)
- Create: `src/test/java/com/handymanhub/integration/CatalogueIntegrationTest.java`

**Schema (V16):**

```sql
trades: id BIGINT AUTO_INCREMENT PK, code VARCHAR(40) NOT NULL UNIQUE, name_en VARCHAR(100) NOT NULL, name_hi VARCHAR(100) NOT NULL
tasks:  id BIGINT AUTO_INCREMENT PK, trade_id BIGINT NOT NULL FK→trades(id), code VARCHAR(60) NOT NULL UNIQUE,
        name_en VARCHAR(150) NOT NULL, name_hi VARCHAR(150) NOT NULL,
        difficulty TINYINT NOT NULL CHECK (difficulty BETWEEN 1 AND 5),
        nos_code VARCHAR(30) NULL, rubric_json TEXT NULL, safety_critical BOOLEAN NOT NULL DEFAULT FALSE
```

Seed rows:

| trade code | name_en | name_hi |
|---|---|---|
| `ELECTRICIAN` | Electrician | बिजली मिस्त्री |

| task code | name_en | name_hi | difficulty | safety_critical |
|---|---|---|---|---|
| `ELEC_CEILING_FAN` | Install ceiling fan with regulator | रेगुलेटर के साथ छत का पंखा लगाना | 3 | false |
| `ELEC_MCB_REPLACE` | Diagnose and replace a faulty MCB | खराब MCB की जाँच करके बदलना | 4 | true |

**Interfaces:**
- Consumes: none
- Produces:
  - `catalogue.TradeCatalogue`, a `@Service`: `boolean tradeExists(Long tradeId)` (used by Task 6)
  - `GET /api/v1/trades` → `List<TradeResponseDto>` (`id, code, nameEn, nameHi`)
  - `GET /api/v1/trades/{code}/tasks` → `List<TaskResponseDto>` (`id, code, nameEn, nameHi, difficulty, safetyCritical, nosCode`), ordered by `difficulty`, then `code`. 404 via `ResourceNotFoundException("Trade not found: " + code)`.

- [ ] **Step 1: Write the failing tests**

```java
@Test
void listsThePilotTradeWithoutLogin() throws Exception {
    mockMvc.perform(get("/api/v1/trades"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.code=='ELECTRICIAN')].nameHi").value("बिजली मिस्त्री"));
}

@Test
void listsTasksInDifficultyOrder() throws Exception {
    mockMvc.perform(get("/api/v1/trades/ELECTRICIAN/tasks"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("ELEC_CEILING_FAN"))
        .andExpect(jsonPath("$[1].code").value("ELEC_MCB_REPLACE"))
        .andExpect(jsonPath("$[1].safetyCritical").value(true));
}

@Test
void unknownTradeIs404() throws Exception {
    mockMvc.perform(get("/api/v1/trades/ASTRONAUT/tasks"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404));
}

@Test
void hindiNamesRoundTrip() {                       // the MySQL CI job is the one that matters
    assertEquals("खराब MCB की जाँच करके बदलना", taskRepository.findByCode("ELEC_MCB_REPLACE").orElseThrow().getNameHi());
}

@Test
void catalogueWritesAreNotExposed() throws Exception {
    mockMvc.perform(post("/api/v1/trades").contentType(APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());     // no write endpoint in Phase 0; anonymous POST hits the auth wall
}
```

The H2 suite runs with `ddl-auto: create-drop` and no Flyway, so the seed rows don't exist there. Insert the same two task rows in the test's `@BeforeEach` using the repositories, and let the MySQL CI job (Flyway) prove the migration's seed.

- [ ] **Step 2: Run them and see them fail**

Run: `./mvnw -B -q test -Dtest=CatalogueIntegrationTest`
Expected: compilation fails (no `catalogue` package). Once it compiles, 404s on `/api/v1/trades`.

- [ ] **Step 3: Write V16, the entities, the repositories (`TradeRepository.findByCode`, `TaskRepository.findByCode`, `TaskRepository.findByTradeIdOrderByDifficultyAscCodeAsc`), `TradeCatalogue`, and the controller, plus the `SecurityConfig` rule**

- [ ] **Step 4: Run the full suite, then the MySQL suite**

Run: `./mvnw -B -q test`, then the same suite against MySQL 8.4. Locally, that's the `SPRING_*` overrides from `.github/workflows/ci.yml`'s `test-mysql` job against a `mysql:8.4` container.
Expected: all pass on both, including `hindiNamesRoundTrip` and `ModularityTest` with four modules.

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/db/migration/V16__create_trades_and_tasks.sql src/main/java/com/handymanhub/catalogue src/main/java/com/handymanhub/identity/security/SecurityConfig.java src/test/java/com/handymanhub
git commit -m "feat: catalogue module with the pilot trade and its tasks"
```

---

### Task 6: Worker and mentor profiles, linked to logins by foreign key

This replaces the email-matching link for workers (spec §4.2). Profiles live in `identity`. They reference the marketplace `workers` row and the catalogue `trades` row **by ID**, with database foreign keys. Existence is checked in code, not by catching a foreign-key violation: the H2 suite builds its schema from entities, so the cross-module foreign keys exist only under Flyway. `identity` asks marketplace through a port it defines, `WorkerListingLookup`, the same pattern as `CustomerLinker` in Task 3. So it gains no dependency on `marketplace`, only on the `catalogue` API.

**Files:**
- Create: `src/main/resources/db/migration/V17__create_worker_and_mentor_profiles.sql`
- Create: `identity/model/{WorkerProfile,MentorProfile}.java`, `identity/repository/{WorkerProfileRepository,MentorProfileRepository}.java`, `identity/ProfileProvisioning.java` (module API, `@Service`), `identity/WorkerListingLookup.java` (port), `marketplace/service/WorkerListingLookupImpl.java`
- Modify: `FlywayOnH2IntegrationTest` (`"16"` → `"17"`)
- Create: `src/test/java/com/handymanhub/integration/ProfileProvisioningIntegrationTest.java`

**Schema (V17):**

```sql
mentor_profiles: id BIGINT AUTO_INCREMENT PK, user_id BIGINT NOT NULL UNIQUE FK→users(id),
                 trade_id BIGINT NOT NULL FK→trades(id), years_experience INT NOT NULL CHECK (years_experience >= 0),
                 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
worker_profiles: id BIGINT AUTO_INCREMENT PK, user_id BIGINT NOT NULL UNIQUE FK→users(id),
                 worker_id BIGINT NOT NULL UNIQUE FK→workers(id),
                 supervising_mentor_id BIGINT NULL FK→mentor_profiles(id),
                 district VARCHAR(80) NOT NULL, preferred_language VARCHAR(5) NOT NULL DEFAULT 'hi'
                     CHECK (preferred_language IN ('hi','en')),
                 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
```

**Interfaces:**
- Consumes: `User.Role.{WORKER,MENTOR}` (Task 4), `TradeCatalogue.tradeExists(Long)` (Task 5)
- Defines: `identity.WorkerListingLookup`, an interface: `boolean workerExists(Long workerId)`. It is implemented in marketplace with `WorkerRepository.existsById`.
- Produces (for the Phase 1 admin onboarding endpoint), all `@Transactional`:
  - `MentorProfile ProfileProvisioning.createMentorProfile(Long userId, Long tradeId, int yearsExperience)`
  - `WorkerProfile ProfileProvisioning.linkWorker(Long userId, Long workerId, Long supervisingMentorProfileId /* nullable */, String district, String preferredLanguage)`
  - `Optional<WorkerProfile> ProfileProvisioning.findWorkerProfileByUserId(Long userId)`

Rules, each an `IllegalArgumentException` with this exact message unless stated otherwise:
- User not found → `ResourceNotFoundException("User not found: " + userId)`
- `createMentorProfile` on a non-MENTOR user → `"User " + userId + " is not a MENTOR"`
- Unknown trade → `"Trade not found: " + tradeId`
- `linkWorker` on a non-WORKER user → `"User " + userId + " is not a WORKER"`
- User already has a worker profile → `"User " + userId + " already has a worker profile"` (checked before insert)
- Worker listing already linked → `"Worker " + workerId + " is already linked to a login"` (checked before insert)
- Worker listing doesn't exist (`workerListingLookup.workerExists` is false) → `"Worker not found: " + workerId`
- `preferredLanguage` not `hi` or `en` → `"Unsupported language: " + preferredLanguage`

- [ ] **Step 1: Write the failing tests**

```java
@Test
void linksAWorkerLoginToItsListing() {
    MentorProfile m = provisioning.createMentorProfile(mentorUser.getId(), electricianTradeId, 12);
    WorkerProfile w = provisioning.linkWorker(workerUser.getId(), existingWorkerId, m.getId(), "Sehore", "hi");
    assertEquals(existingWorkerId, w.getWorkerId());
    assertEquals(Optional.of(w.getId()), provisioning.findWorkerProfileByUserId(workerUser.getId()).map(WorkerProfile::getId));
}

@Test
void linkingAUserOrWorkerTwiceIsRejected() {
    provisioning.linkWorker(workerUser.getId(), existingWorkerId, null, "Sehore", "hi");
    var sameUser = assertThrows(IllegalArgumentException.class,
        () -> provisioning.linkWorker(workerUser.getId(), otherWorkerId, null, "Sehore", "hi"));
    assertEquals("User " + workerUser.getId() + " already has a worker profile", sameUser.getMessage());
    var sameWorker = assertThrows(IllegalArgumentException.class,
        () -> provisioning.linkWorker(secondWorkerUser.getId(), existingWorkerId, null, "Sehore", "hi"));
    assertEquals("Worker " + existingWorkerId + " is already linked to a login", sameWorker.getMessage());
}

@Test void rejectsWrongRoles()           { /* CUSTOMER into linkWorker; WORKER into createMentorProfile → exact messages */ }
@Test void rejectsUnknownTradeAndWorker() { /* tradeId 999_999 / workerId 999_999 → exact messages */ }
@Test void rejectsUnsupportedLanguage()   { /* "fr" → "Unsupported language: fr" */ }
```

- [ ] **Step 2: Run them and see them fail**

Run: `./mvnw -B -q test -Dtest=ProfileProvisioningIntegrationTest`
Expected: compilation fails (no `ProfileProvisioning`).

- [ ] **Step 3: Write V17, the entities (plain `Long` ID fields, no JPA relations across modules), the repositories, `WorkerListingLookup` + its marketplace implementation, and `ProfileProvisioning`**

- [ ] **Step 4: Run the full suite and the MySQL suite**

Expected: all pass on both, `ModularityTest` included. Verify on MySQL with `SHOW CREATE TABLE worker_profiles` that all three foreign keys and both unique keys exist.

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/db/migration/V17__create_worker_and_mentor_profiles.sql src/main/java/com/handymanhub/identity src/test/java/com/handymanhub
git commit -m "feat: worker and mentor profiles linked to logins by foreign key"
```

---

## Phase 0 exit check

- [ ] Both CI jobs are green on the PR.
- [ ] `grep -rn "ddl-auto: update" src/main/resources` prints nothing.
- [ ] `ModularityTest` passes with modules `{shared, identity, marketplace, catalogue}`, and `target/spring-modulith-docs/` holds the module diagrams. Attach them to the PR description.
- [ ] The README's endpoint table lists `GET /api/v1/trades` and `GET /api/v1/trades/{code}/tasks`; "Known limitations" no longer lists the email-based worker link or skipped Flyway.
