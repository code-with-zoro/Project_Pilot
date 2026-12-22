create table symbol_index (
    file_id uuid primary key references source_files(id) on delete cascade,
    event_id uuid not null references code_events(id) on delete cascade,
    prior_paths text,
    complete boolean not null
);
create table code_symbols (
    file_id uuid not null references symbol_index(file_id) on delete cascade,
    symbol_id varchar(512) not null,
    kind varchar(64),
    signature text,
    primary key(file_id,symbol_id)
);
create table code_dependencies (
    id uuid primary key,
    file_id uuid not null references symbol_index(file_id) on delete cascade,
    symbol_id varchar(512) not null,
    dependent_path varchar(1024) not null,
    caller varchar(512),
    reference_type varchar(64) not null,
    start_line integer not null,
    end_line integer not null,
    snippet text
);
create index dependencies_target on code_dependencies(file_id,symbol_id);
create index dependencies_caller on code_dependencies(dependent_path);
create table impact_reports (
    id uuid primary key,
    project_id uuid not null references projects(id) on delete cascade,
    file_id uuid not null references source_files(id) on delete cascade,
    snapshot_id uuid not null references snapshots(event_id) on delete cascade,
    state varchar(20) not null,
    evidence text not null,
    result text,
    lease uuid,
    due timestamp with time zone default current_timestamp not null,
    attempts integer default 0 not null,
    failure varchar(120),
    created_at timestamp with time zone default current_timestamp not null
);
create index impact_work on impact_reports(state,due);
