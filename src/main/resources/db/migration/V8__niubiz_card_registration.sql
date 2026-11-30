ALTER TABLE payment_orders ADD COLUMN sandbox_pro boolean NOT NULL DEFAULT false;

CREATE TABLE niubiz_sandbox_card_sessions (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL,
    purchase_number bigint NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    method_id uuid REFERENCES payment_methods(id)
);
