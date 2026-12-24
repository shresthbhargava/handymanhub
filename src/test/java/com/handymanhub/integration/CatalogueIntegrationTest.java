package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.catalogue.model.Task;
import com.handymanhub.catalogue.model.Trade;
import com.handymanhub.catalogue.repository.TaskRepository;
import com.handymanhub.catalogue.repository.TradeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class CatalogueIntegrationTest extends AbstractIntegrationTest {

    static final String MCB_HI = "खराब MCB की जाँच करके बदलना";

    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired TradeRepository tradeRepository;
    @Autowired TaskRepository taskRepository;

    // The fast suite builds its schema from the entities (no Flyway), so the V16
    // seed rows are not there; insert the same rows. The MySQL CI job runs V16.
    // Each row is checked on its own: the database is shared between test
    // classes, so "the trade exists" does not mean its tasks do.
    @BeforeEach
    void seedPilotTradeIfMissing() {
        Long tradeId = tradeRepository.findByCode("ELECTRICIAN")
                .map(Trade::getId)
                .orElseGet(() -> {
                    Trade t = new Trade();
                    t.setCode("ELECTRICIAN");
                    t.setNameEn("Electrician");
                    t.setNameHi("बिजली मिस्त्री");
                    return tradeRepository.save(t).getId();
                });
        if (taskRepository.findByCode("ELEC_MCB_REPLACE").isEmpty()) {
            taskRepository.save(task(tradeId, "ELEC_MCB_REPLACE", "Diagnose and replace a faulty MCB", MCB_HI, 4, true));
        }
        if (taskRepository.findByCode("ELEC_CEILING_FAN").isEmpty()) {
            taskRepository.save(task(tradeId, "ELEC_CEILING_FAN", "Install ceiling fan with regulator",
                    "रेगुलेटर के साथ छत का पंखा लगाना", 3, false));
        }
    }

    @Test
    void listsThePilotTradeWithoutLogin() throws Exception {
        mvc.perform(get("/api/v1/trades"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code=='ELECTRICIAN')].nameHi").value("बिजली मिस्त्री"));
    }

    @Test
    void listsTasksInDifficultyOrder() throws Exception {
        mvc.perform(get("/api/v1/trades/ELECTRICIAN/tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("ELEC_CEILING_FAN"))
                .andExpect(jsonPath("$[1].code").value("ELEC_MCB_REPLACE"))
                .andExpect(jsonPath("$[1].safetyCritical").value(true))
                .andExpect(jsonPath("$[1].difficulty").value(4));
    }

    @Test
    void unknownTradeIs404() throws Exception {
        mvc.perform(get("/api/v1/trades/ASTRONAUT/tasks"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void unknownTradeIs404OverRealHttp() {
        ResponseEntity<String> res = http.getForEntity("/api/v1/trades/ASTRONAUT/tasks", String.class);
        assertEquals(HttpStatus.NOT_FOUND, res.getStatusCode());
    }

    @Test
    void hindiNamesRoundTrip() {
        assertEquals(MCB_HI, taskRepository.findByCode("ELEC_MCB_REPLACE").orElseThrow().getNameHi());
    }

    @Test
    void catalogueWritesAreNotExposed() throws Exception {
        mvc.perform(post("/api/v1/trades").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    private Task task(Long tradeId, String code, String en, String hi, int difficulty, boolean safety) {
        Task k = new Task();
        k.setTradeId(tradeId);
        k.setCode(code);
        k.setNameEn(en);
        k.setNameHi(hi);
        k.setDifficulty(difficulty);
        k.setSafetyCritical(safety);
        return k;
    }
}
