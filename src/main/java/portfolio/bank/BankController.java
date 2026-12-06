package portfolio.bank;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class BankController {
    private final Ledger ledger;

    BankController(Ledger ledger) {
        this.ledger = ledger;
    }

    record TransferRequest(@NotNull UUID sourceId, @NotNull UUID destinationId,
                           @NotNull @Positive Long amountCents) {}

    @GetMapping("/accounts")
    List<Ledger.Account> accounts() {
        return ledger.accounts();
    }

    @GetMapping("/accounts/{id}/transfers")
    List<Ledger.Transfer> history(@PathVariable UUID id) {
        return ledger.history(id);
    }

    @PostMapping("/transfers")
    Ledger.Transfer transfer(@RequestHeader("Idempotency-Key")
                             @Pattern(regexp = "[A-Za-z0-9._-]{1,80}") String key,
                             @Valid @RequestBody TransferRequest request) {
        return ledger.transfer(request.sourceId(), request.destinationId(), request.amountCents(), key);
    }
}
