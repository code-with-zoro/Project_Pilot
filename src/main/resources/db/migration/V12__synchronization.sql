create table path_fences (
    integration_id uuid not null references integrations(id) on delete cascade,
    path varchar(1024) not null,
    revision bigint not null,
    primary key(integration_id,path)
);
