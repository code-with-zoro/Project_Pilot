create table documents (
    id uuid primary key,
    project_id uuid not null references projects(id) on delete cascade,
    name varchar(255) not null,
    url varchar(2048),
    framework varchar(100),
    framework_version varchar(80),
    fingerprint varchar(64) not null,
    payload text,
    state varchar(20) not null,
    generation integer default 1 not null,
    content_hash varchar(64),
    embedding_key varchar(64),
    indexed_at timestamp with time zone,
    chunk_count integer default 0 not null,
    failure varchar(120),
    lease uuid,
    due timestamp with time zone default current_timestamp not null,
    attempts integer default 0 not null,
    unique(project_id,fingerprint)
);
create index document_work on documents(state,due);
create table document_chunks (
    id uuid primary key,
    document_id uuid not null references documents(id) on delete cascade,
    generation integer not null,
    ordinal integer not null,
    section varchar(255) not null,
    body text not null,
    dimensions integer not null,
    unique(document_id,generation,ordinal)
);
