package fr.scopas.tutorials.payments;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 34)
    private String debtorIban;

    @Column(nullable = false, length = 34)
    private String creditorIban;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 140)
    private String reference;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false)
    private Instant createdAt;

    protected Transfer() {
    }

    public static Transfer from(TransferRequest request) {
        Transfer t = new Transfer();
        t.debtorIban = request.debtorIban();
        t.creditorIban = request.creditorIban();
        t.amount = request.amount();
        t.currency = request.currency();
        t.reference = request.reference();
        t.status = "ACCEPTED";
        t.createdAt = Instant.now();
        return t;
    }

    public Long getId() {
        return id;
    }

    public String getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDebtorIban() {
        return debtorIban;
    }

    public String getCreditorIban() {
        return creditorIban;
    }
}
