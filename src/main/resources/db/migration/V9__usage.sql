create table ai_limits (
    scope_id uuid primary key,
    account_id uuid not null references accounts(id) on delete cascade,
    project_id uuid references projects(id) on delete cascade,
    config text not null
);
create table ai_prices (
    account_id uuid not null references accounts(id) on delete cascade,
    provider varchar(32) not null,
    model varchar(160) not null,
    input_rate numeric(18,8) not null,
    output_rate numeric(18,8) not null,
    context_tokens integer not null,
    primary key(account_id,provider,model)
);
create table ai_usage (
    id uuid primary key,
    account_id uuid not null references accounts(id) on delete cascade,
    project_id uuid references projects(id) on delete set null,
    provider varchar(32) not null,
    model varchar(160) not null,
    operation varchar(64) not null,
    embedding boolean not null,
    attempt integer not null,
    started timestamp with time zone not null,
    status varchar(30) not null,
    input_tokens bigint,
    output_tokens bigint,
    total_tokens bigint,
    estimated numeric(22,10),
    reported numeric(22,10),
    latency_ms bigint,
    charged_tokens bigint not null,
    charged_usd numeric(22,10)
);
create index usage_account on ai_usage(account_id,started);
create index usage_project on ai_usage(project_id,started);
