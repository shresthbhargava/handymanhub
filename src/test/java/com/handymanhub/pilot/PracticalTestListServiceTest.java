package com.handymanhub.pilot;

import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.catalogue.TradeInfo;
import com.handymanhub.identity.User;
import com.handymanhub.pilot.dto.PracticalTestListRequestDto;
import com.handymanhub.pilot.model.PracticalTestList;
import com.handymanhub.pilot.repository.PracticalTestListRepository;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import com.handymanhub.pilot.service.PracticalTestListService;
import com.handymanhub.shared.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

// Only a second (trade, version) means "another draft was just made".
@ExtendWith(MockitoExtension.class)
class PracticalTestListServiceTest {

    @Mock PracticalTestListRepository lists;
    @Mock PracticalTestRepository tests;
    @Mock TradeCatalogue catalogue;
    @Mock AuditService audit;

    private final User admin = User.builder().name("Admin").email("admin@example.com")
            .password("x").role(User.Role.ADMIN).build();

    private void createFailingWith(String databaseMessage) {
        when(catalogue.findTrade(1L)).thenReturn(Optional.of(new TradeInfo(1L, "ELEC", "Electrician", "बिजली")));
        when(lists.saveAndFlush(any(PracticalTestList.class))).thenThrow(new DataIntegrityViolationException(
                "could not execute statement", new SQLIntegrityConstraintViolationException(databaseMessage)));
        new PracticalTestListService(lists, tests, catalogue, audit, Clock.systemUTC())
                .create(admin, new PracticalTestListRequestDto(1L, List.of()));
    }

    @Test
    void aDuplicateVersionIsADraftThatAlreadyExists() {
        ConflictException refused = assertThrows(ConflictException.class, () -> createFailingWith(
                "Duplicate entry '1-1' for key 'practical_test_lists.uq_practical_test_lists_trade_version'"));
        assertTrue(refused.getMessage().contains("already has a draft"), refused.getMessage());
    }

    @Test
    void anyOtherIntegrityErrorIsNotCalledADraft() {
        assertThrows(DataIntegrityViolationException.class, () -> createFailingWith(
                "Cannot add or update a child row: a foreign key constraint fails (`fk_practical_test_lists_creator`)"));
    }
}
