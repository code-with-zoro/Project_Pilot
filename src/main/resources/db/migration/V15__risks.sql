create table risk_findings (
    id uuid primary key,
    project_id uuid not null references projects(id) on delete cascade,
    impact_id uuid not null references impact_reports(id) on delete cascade,
    file_id uuid not null references source_files(id) on delete cascade,
    revision bigint not null,
    identity_key uuid not null,
    category varchar(64) not null,
    severity varchar(24) not null,
    symbol text not null,
    report text not null,
    created_at timestamp with time zone default current_timestamp not null,
    unique(impact_id, identity_key)
);
create index risk_project on risk_findings(project_id,file_id,revision,identity_key);
create table risk_resolutions (
    risk_id uuid primary key references risk_findings(id) on delete cascade,
    snapshot_id uuid not null references snapshots(event_id) on delete cascade,
    revision bigint not null,
    decided_at timestamp with time zone default current_timestamp not null
);
