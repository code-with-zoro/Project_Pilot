alter table projects add column network_mode varchar(32) default 'OFFLINE' not null;
update projects set network_mode='HOSTED' where local_only=false;
alter table integrations add column expires_at timestamp with time zone;
update integrations set expires_at=current_timestamp + interval '30' day where token_hash is not null;
alter table documents add column created_at timestamp with time zone default current_timestamp not null;
create table retention (
    project_id uuid primary key references projects(id) on delete cascade,
    history_days int not null,
    document_days int not null,
    chat_days int not null,
    memory_days int not null,
    quota_bytes bigint not null
);
