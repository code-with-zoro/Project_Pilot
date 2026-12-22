create table integrations (
    id uuid primary key,
    project_id uuid not null references projects(id) on delete cascade,
    workspace_id varchar(128) not null,
    token_hash varchar(64) unique,
    paired boolean not null default false,
    heartbeat timestamp with time zone,
    received timestamp with time zone,
    last_error varchar(80),
    unique(project_id, workspace_id)
);

create table source_files (
    id uuid primary key,
    integration_id uuid not null references integrations(id) on delete cascade,
    path varchar(1024) not null,
    revision bigint not null,
    digest varchar(64),
    deleted boolean not null,
    unique(integration_id, path)
);

create table code_events (
    id uuid primary key,
    integration_id uuid not null references integrations(id) on delete cascade,
    event_key varchar(128) not null,
    event_type varchar(40) not null,
    fingerprint varchar(64) not null,
    metadata text not null,
    file_id uuid references source_files(id) on delete cascade,
    outcome varchar(32) not null,
    received timestamp with time zone not null,
    unique(integration_id,event_key)
);

create table snapshots (
    event_id uuid primary key references code_events(id) on delete cascade,
    file_id uuid not null references source_files(id) on delete cascade,
    revision bigint not null,
    path varchar(1024) not null,
    digest varchar(64),
    source_text text,
    unique(file_id, revision)
);

create table intake_outbox (
    event_id uuid primary key references code_events(id) on delete cascade,
    file_id uuid not null references source_files(id) on delete cascade,
    state varchar(20) not null,
    attempts integer not null default 0,
    due timestamp with time zone not null
);
create index outbox_due on intake_outbox(state,due);
create index outbox_file on intake_outbox(file_id,state);

create table review_jobs (
    event_id uuid primary key references code_events(id) on delete cascade,
    file_id uuid not null references source_files(id) on delete cascade,
    state varchar(20) not null
);
create index jobs_file on review_jobs(file_id,state);
