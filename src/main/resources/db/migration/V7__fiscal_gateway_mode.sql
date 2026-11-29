-- Persist the gateway for each prepared summary so a profile/config change cannot re-route it.
ALTER TABLE fiscal_summaries ADD COLUMN gateway_mode TEXT
    CHECK (gateway_mode IN ('local', 'beta', 'production'));

UPDATE fiscal_summaries s SET gateway_mode = CASE
    WHEN NOT d.test_mode THEN 'production'
    WHEN s.ticket LIKE 'local:%' OR s.status = 'LOCAL_ACCEPTED' THEN 'local'
    WHEN s.ticket IS NOT NULL OR s.status LIKE 'TEST_%' THEN 'beta'
    END
FROM billing_documents d WHERE d.id = s.document_id;

-- The old schema cannot establish which test gateway prepared a summary without a ticket.
UPDATE billing_documents d SET response =
    'Fiscal gateway must be verified for this legacy summary before submitting it'
FROM fiscal_summaries s WHERE s.document_id = d.id AND s.gateway_mode IS NULL AND s.status = 'PENDING';
