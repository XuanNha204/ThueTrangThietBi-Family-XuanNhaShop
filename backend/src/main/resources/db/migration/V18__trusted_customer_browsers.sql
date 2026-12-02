create table trusted_customer_browser (
    token_digest bytea primary key check (octet_length(token_digest) = 32),
    account_id uuid not null references user_account(id) on delete cascade,
    credential_version bigint not null,
    expires_at timestamptz not null
);

create index trusted_customer_browser_expiry on trusted_customer_browser(expires_at);
create index trusted_customer_browser_account on trusted_customer_browser(account_id);
