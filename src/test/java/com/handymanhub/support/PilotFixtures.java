package com.handymanhub.support;

import com.handymanhub.catalogue.model.Task;
import com.handymanhub.catalogue.model.Trade;
import com.handymanhub.catalogue.repository.TaskRepository;
import com.handymanhub.catalogue.repository.TradeRepository;
import com.handymanhub.identity.ConsentMethod;
import com.handymanhub.identity.User;
import com.handymanhub.identity.dto.request.LoginRequestDto;
import com.handymanhub.identity.dto.request.NewAssessorRequestDto;
import com.handymanhub.identity.dto.request.NewMentorRequestDto;
import com.handymanhub.identity.dto.request.NewWorkerRequestDto;
import com.handymanhub.identity.dto.request.RegisterRequestDto;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import com.handymanhub.identity.dto.response.MentorCreatedDto;
import com.handymanhub.identity.dto.response.WorkerCreatedDto;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.service.AuthService;
import com.handymanhub.identity.service.OnboardingService;
import com.handymanhub.identity.service.PinLoginService;
import com.handymanhub.marketplace.service.WorkerService;
import com.handymanhub.pilot.dto.PracticalTestListDto;
import com.handymanhub.pilot.dto.PracticalTestListFreezeDto;
import com.handymanhub.pilot.dto.PracticalTestListRequestDto;
import com.handymanhub.pilot.service.PracticalTestListService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Test data for integration tests, which share one database. Every call creates
 * new rows with unique values through the real services, and tokens come from
 * real logins.
 */
@TestComponent
public class PilotFixtures {

    public record TradeRef(Long tradeId, String code) {}

    public record TaskRef(Long taskId, String code) {}

    /** mentorProfileId is set for mentors only; phone and pin are null for admins. */
    public record TestStaff(Long userId, Long mentorProfileId, String phone, String pin, String token) {}

    public record TestCustomer(Long userId, Long customerId, String token) {}

    public record TestWorker(Long userId, Long workerProfileId, Long workerListingId,
                             String phone, String pin, String token) {}

    @Autowired OnboardingService onboarding;
    @Autowired PinLoginService pinLogin;
    @Autowired AuthService authService;
    @Autowired WorkerService workerService;
    @Autowired TradeRepository trades;
    @Autowired TaskRepository tasks;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PracticalTestListService practicalTestLists;
    @Autowired MutableClock clock;

    /** When fixtures freeze lists: before any test a test records. */
    public static final Instant LIST_FROZEN_AT = Instant.parse("2000-01-01T00:00:00Z");

    public TradeRef trade() {
        Trade trade = new Trade();
        trade.setCode(uniqueCode());
        trade.setNameEn("Test trade");
        trade.setNameHi("परीक्षण व्यवसाय");
        trade = trades.save(trade);
        return new TradeRef(trade.getId(), trade.getCode());
    }

    public TaskRef task(Long tradeId, int difficulty, boolean safetyCritical) {
        Task task = new Task();
        task.setTradeId(tradeId);
        task.setCode(uniqueCode());
        task.setNameEn("Test task");
        task.setNameHi("परीक्षण कार्य");
        task.setDifficulty(difficulty);
        task.setSafetyCritical(safetyCritical);
        task = tasks.save(task);
        return new TaskRef(task.getId(), task.getCode());
    }

    /**
     * A new list of the trade, frozen at LIST_FROZEN_AT, so that it is the trade's
     * current list and no test is dated before it. The clock is put back after.
     */
    public Long frozenList(Long tradeId, Long... taskIds) {
        return freeze(tradeId, List.of(taskIds), null);
    }

    /**
     * A list a test of the task can be recorded under: the trade's current list if
     * the task is on it, otherwise a new version of it with the task added, frozen
     * as frozenList does (confirmed, if tests are under the current one).
     */
    public Long listFor(Long taskId) {
        Long tradeId = tasks.findById(taskId).orElseThrow().getTradeId();
        Optional<PracticalTestListDto> current = practicalTestLists.ofTrade(tradeId).stream()
                .filter(PracticalTestListDto::current).findFirst();
        Set<Long> taskIds = new LinkedHashSet<>();
        if (current.isPresent()) {
            current.get().tasks().forEach(task -> taskIds.add(task.taskId()));
            if (taskIds.contains(taskId)) {
                return current.get().id();
            }
        }
        taskIds.add(taskId);
        boolean overTests = current.isPresent() && current.get().testCount() > 0;
        return freeze(tradeId, List.copyOf(taskIds),
                overTests ? new PracticalTestListFreezeDto(true, "Test fixture: adds a task") : null);
    }

    private Long freeze(Long tradeId, List<Long> taskIds, PracticalTestListFreezeDto confirm) {
        User admin = adminUser();
        Instant now = clock.instant();
        clock.set(LIST_FROZEN_AT);
        try {
            Long id = practicalTestLists.create(admin, new PracticalTestListRequestDto(tradeId, taskIds)).id();
            practicalTestLists.freeze(admin, id, confirm);
            return id;
        } finally {
            clock.set(now);
        }
    }

    public TestStaff mentor(Long tradeId) {
        String phone = phone();
        String pin = pin();
        MentorCreatedDto created = onboarding.onboardMentor(
                adminUser(), new NewMentorRequestDto("Test Mentor", phone, pin, tradeId, 5));
        return new TestStaff(created.userId(), created.mentorProfileId(), phone, pin, pinToken(phone, pin));
    }

    public TestStaff assessor() {
        String phone = phone();
        String pin = pin();
        Long userId = onboarding.onboardAssessor(
                adminUser(), new NewAssessorRequestDto("Test Assessor", phone, pin)).userId();
        return new TestStaff(userId, null, phone, pin, pinToken(phone, pin));
    }

    public TestStaff admin() {
        String password = UUID.randomUUID().toString();
        User admin = saveAdmin(passwordEncoder.encode(password));
        LoginRequestDto login = new LoginRequestDto();
        login.setEmail(admin.getEmail());
        login.setPassword(password);
        return new TestStaff(admin.getId(), null, null, null, authService.login(login).getToken());
    }

    public TestCustomer customer() {
        RegisterRequestDto register = new RegisterRequestDto();
        register.setName("Test Customer");
        register.setEmail(email());
        register.setPassword(UUID.randomUUID().toString());
        AuthResponseDto session = authService.register(register);
        return new TestCustomer(session.getUserId(), session.getCustomerId(), session.getToken());
    }

    /** A worker with a marketplace listing and self consent; the supervisor may be null. */
    public TestWorker worker(Long supervisingMentorProfileId) {
        String phone = phone();
        String pin = pin();
        Long listingId = workerService.create("Test Worker", phone, "110001", new BigDecimal("500"), null).getId();
        WorkerCreatedDto created = onboarding.onboardWorker(adminUser(), new NewWorkerRequestDto(
                "Test Worker", phone, pin, listingId, supervisingMentorProfileId, "Test District", "hi",
                new NewWorkerRequestDto.ConsentDto("consent-v1", "hi", ConsentMethod.SELF.name(), null)));
        return new TestWorker(created.userId(), created.workerProfileId(), listingId, phone, pin,
                pinToken(phone, pin));
    }

    private String pinToken(String phone, String pin) {
        return pinLogin.login(phone, pin).getToken();
    }

    // The admin acting in an onboarding; it never logs in, so no BCrypt.
    private User adminUser() {
        return saveAdmin(UUID.randomUUID().toString());
    }

    private User saveAdmin(String passwordHash) {
        return users.save(User.builder()
                .name("Test Admin")
                .email(email())
                .password(passwordHash)
                .role(User.Role.ADMIN)
                .build());
    }

    private static String uniqueCode() {
        return "PF_" + UUID.randomUUID().toString().replace("-", "");
    }

    private static String email() {
        return "pf-" + UUID.randomUUID() + "@test.invalid";
    }

    private static String phone() {
        return "9" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }

    private static String pin() {
        return String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}
