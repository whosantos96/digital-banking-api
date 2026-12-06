package portfolio.bank;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Ledger {
    private final JdbcClient db;

    Ledger(JdbcClient db) {
        this.db = db;
    }

    record Account(UUID id, String label, long balanceCents) {}
    record Transfer(UUID id, UUID sourceId, UUID destinationId, long amountCents, OffsetDateTime createdAt) {}

    List<Account> accounts() {
        return db.sql("SELECT * FROM account ORDER BY id").query(Ledger::readAccount).list();
    }

    List<Transfer> history(UUID accountId) {
        db.sql("SELECT * FROM account WHERE id = :id").param("id", accountId)
                .query(Ledger::readAccount).optional().orElseThrow(Ledger::unknownAccount);
        return db.sql("""
                SELECT * FROM transfer
                WHERE source_id = :account OR destination_id = :account
                ORDER BY created_at DESC, id DESC LIMIT 50
                """).param("account", accountId).query(Ledger::readTransfer).list();
    }

    @Transactional
    Transfer transfer(UUID source, UUID destination, long amount, String key) {
        if (source.equals(destination) || amount <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid transfer");
        }
        // Acquire both account locks in stable order, even for reverse transfers.
        boolean sourceFirst = source.compareTo(destination) < 0;
        Account first = lock(sourceFirst ? source : destination);
        Account second = lock(sourceFirst ? destination : source);
        Account debit = sourceFirst ? first : second;
        Account credit = sourceFirst ? second : first;

        var previous = db.sql("""
                SELECT * FROM transfer WHERE source_id = :source AND request_key = :key
                """).param("source", source).param("key", key).query(Ledger::readTransfer).optional();
        if (previous.isPresent()) {
            Transfer saved = previous.get();
            if (!saved.destinationId().equals(destination) || saved.amountCents() != amount) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key already used");
            }
            return saved;
        }
        if (debit.balanceCents() < amount) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient funds");
        }
        if (Long.MAX_VALUE - credit.balanceCents() < amount) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Destination balance limit reached");
        }

        setBalance(source, debit.balanceCents() - amount);
        setBalance(destination, credit.balanceCents() + amount);
        UUID id = UUID.randomUUID();
        db.sql("""
                INSERT INTO transfer(id, source_id, destination_id, amount_cents, request_key)
                VALUES (:id, :source, :destination, :amount, :key)
                """).param("id", id).param("source", source).param("destination", destination)
                .param("amount", amount).param("key", key).update();
        return db.sql("SELECT * FROM transfer WHERE id = :id")
                .param("id", id).query(Ledger::readTransfer).single();
    }

    private Account lock(UUID id) {
        return db.sql("SELECT * FROM account WHERE id = :id FOR UPDATE").param("id", id)
                .query(Ledger::readAccount).optional().orElseThrow(Ledger::unknownAccount);
    }

    private void setBalance(UUID id, long cents) {
        db.sql("UPDATE account SET balance_cents = :cents WHERE id = :id")
                .param("cents", cents).param("id", id).update();
    }

    private static ResponseStatusException unknownAccount() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found");
    }

    private static Account readAccount(ResultSet row, int index) throws SQLException {
        return new Account(row.getObject("id", UUID.class), row.getString("label"),
                row.getLong("balance_cents"));
    }

    private static Transfer readTransfer(ResultSet row, int index) throws SQLException {
        return new Transfer(row.getObject("id", UUID.class), row.getObject("source_id", UUID.class),
                row.getObject("destination_id", UUID.class), row.getLong("amount_cents"),
                row.getObject("created_at", OffsetDateTime.class));
    }
}
