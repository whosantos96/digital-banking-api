package portfolio.bank;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class BankTest {
    private static final UUID SOURCE = new UUID(0, 1);
    private static final UUID DESTINATION = new UUID(0, 2);
    @Autowired MockMvc http;
    @Autowired Ledger ledger;
    @Autowired JdbcClient db;

    @BeforeEach
    void resetBalances() {
        db.sql("DELETE FROM transfer").update();
        db.sql("UPDATE account SET balance_cents = :cents WHERE id = :id")
                .param("cents", 25000).param("id", SOURCE).update();
        db.sql("UPDATE account SET balance_cents = :cents WHERE id = :id")
                .param("cents", 10000).param("id", DESTINATION).update();
    }

    @Test
    void transferRetryAndConflictingKey() throws Exception {
        send("payment-1", 1000).andExpect(status().isOk())
                .andExpect(jsonPath("$.amountCents").value(1000));
        send("payment-1", 1000).andExpect(status().isOk());
        send("payment-1", 2000).andExpect(status().isConflict());
        http.perform(get("/api/accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceCents").value(24000))
                .andExpect(jsonPath("$[1].balanceCents").value(11000));
        http.perform(get("/api/accounts/" + SOURCE + "/transfers"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void validatesAmountsAndRejectsOverdraft() throws Exception {
        send("new-key", -5).andExpect(status().isBadRequest());
        send("bad key", 100).andExpect(status().isBadRequest());
        send("overspend", 25001).andExpect(status().isConflict());
        assertTrue(ledger.history(SOURCE).isEmpty());
        assertEquals(25000L, ledger.accounts().getFirst().balanceCents());
    }

    @Test
    void concurrentSpendingCannotOverdraw() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Callable<Boolean>> transfers = List.of(
                    () -> attempt("concurrent-1"), () -> attempt("concurrent-2"));
            var results = pool.invokeAll(transfers, 10, TimeUnit.SECONDS);
            assertNotEquals(results.get(0).get(), results.get(1).get());
            assertEquals(1, ledger.history(SOURCE).size());
            assertEquals(5000L, ledger.accounts().getFirst().balanceCents());
            assertEquals(35000L, ledger.accounts().stream().mapToLong(Ledger.Account::balanceCents).sum());
        }
    }

    private boolean attempt(String key) {
        try {
            ledger.transfer(SOURCE, DESTINATION, 20000, key);
            return true;
        } catch (ResponseStatusException exception) {
            assertEquals(409, exception.getStatusCode().value());
            return false;
        }
    }

    private ResultActions send(String key, long amount) throws Exception {
        String payload = """
                {"sourceId":"%s","destinationId":"%s","amountCents":%d}
                """.formatted(SOURCE, DESTINATION, amount);
        return http.perform(post("/api/transfers").contentType("application/json")
                .header("Idempotency-Key", key).content(payload));
    }
}
