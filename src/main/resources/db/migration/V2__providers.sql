alter table projects add column local_only boolean default true not null;

create table ai_providers (
    id uuid primary key,
    project_id uuid not null references projects(id) on delete cascade,
    provider varchar(32) not null,
    purpose varchar(16) not null,
    model varchar(160) not null,
    base_url varchar(512) not null,
    encrypted_key text,
    temperature double precision,
    max_tokens integer not null,
    timeout_seconds integer not null,
    selected boolean not null,
    version bigint not null,
    created_at timestamp with time zone default current_timestamp not null
);
create index providers_project on ai_providers(project_id, purpose);
