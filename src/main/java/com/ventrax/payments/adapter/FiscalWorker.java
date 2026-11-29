package com.ventrax.payments.adapter;

import com.ventrax.payments.application.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
public class FiscalWorker {
    private final JdbcTemplate db;
    private final FiscalService fiscal;
    private final TaxGateway gateway;
    private final TaxConfiguration configuration;

    public FiscalWorker(JdbcTemplate db, FiscalService fiscal, TaxGateway gateway,
            TaxConfiguration configuration) {
        this.db = db;
        this.fiscal = fiscal;
        this.gateway = gateway;
        this.configuration = configuration;
    }

    @Scheduled(fixedDelayString = "${smartgn.worker-delay:1000}")
    public void run() {
        if ("disabled".equals(configuration.mode)) return;
        for (var d : db.queryForList("SELECT id FROM billing_documents WHERE xml IS NULL AND test_mode=? LIMIT 5",
                gateway.testMode()))
            try {
                fiscal.prepare((UUID) d.get("id"));
            } catch (Exception e) {
                db.update(
                        "UPDATE billing_documents SET response='Signing or fiscal configuration"
                                + " unavailable' WHERE id=?",
                        d.get("id"));
            }
        UUID claim = UUID.randomUUID();
        var jobs =
                db.queryForList(
                        "UPDATE fiscal_summaries SET lease_id=?,lease_until=now()+interval '45"
                            + " seconds' WHERE id=(SELECT id FROM fiscal_summaries s WHERE EXISTS (SELECT 1 FROM billing_documents d"
                            + " WHERE d.id=s.document_id AND d.test_mode=?) AND gateway_mode=? AND status IN"
                            + " ('PENDING','SUBMITTED') AND available_at<=now() AND (lease_until IS"
                            + " NULL OR lease_until<now()) ORDER BY available_at LIMIT 1 FOR UPDATE"
                            + " SKIP LOCKED) RETURNING *",
                        claim, gateway.testMode(), configuration.mode);
        for (var j : jobs) {
            UUID id = (UUID) j.get("id");
            TaxGateway.Receipt receipt;
            try {
                receipt =
                        j.get("ticket") == null
                                ? gateway.submit(
                                        j.get("name").toString(),
                                        XmlSupport.zip(
                                                j.get("name") + ".xml",
                                                j.get("xml")
                                                        .toString()
                                                        .getBytes(StandardCharsets.UTF_8)))
                                : gateway.poll(j.get("ticket").toString());
            } catch (TaxGateway.Rejected rejected) {
                receipt = new TaxGateway.Receipt(
                                gateway.testMode() ? "TEST_REJECTED" : "REJECTED",
                                j.get("ticket") == null ? null : j.get("ticket").toString(),
                                rejected.code + ": " + rejected.getMessage(),
                                null);
            } catch (IllegalArgumentException | IllegalStateException e) {
                fiscal.retry(id, claim, e.getMessage());
                continue;
            }
            fiscal.accept(id, claim, receipt);
        }
    }
}
