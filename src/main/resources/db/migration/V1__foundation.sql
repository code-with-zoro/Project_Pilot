create table accounts (
    id uuid primary key,
    email varchar(254) not null unique,
    password_hash varchar(100) not null,
    refresh_hash varchar(64) unique,
    refresh_until timestamp with time zone,
    created_at timestamp with time zone default current_timestamp not null
);

create table projects (
    id uuid primary key,
    owner_id uuid not null references accounts(id) on delete cascade,
    name varchar(120) not null,
    version bigint not null,
    created_at timestamp with time zone default current_timestamp not null,
    updated_at timestamp with time zone not null
);
create index projects_owner on projects(owner_id);
