CREATE TABLE IF NOT EXISTS account (
    id UUID PRIMARY KEY,
    label VARCHAR(80) NOT NULL,
    balance_cents BIGINT NOT NULL CHECK (balance_cents >= 0)
);
CREATE TABLE IF NOT EXISTS transfer (
    id UUID PRIMARY KEY,
    source_id UUID NOT NULL REFERENCES account(id),
    destination_id UUID NOT NULL REFERENCES account(id),
    amount_cents BIGINT NOT NULL CHECK (amount_cents > 0),
    request_key VARCHAR(80) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    UNIQUE (source_id, request_key),
    CHECK (source_id <> destination_id)
);
CREATE INDEX IF NOT EXISTS transfer_destination ON transfer(destination_id);
