alter table code_dependencies add column evidence_revision bigint;
alter table code_dependencies add column evidence_event uuid;
alter table code_symbols add column change_type varchar(20);
alter table symbol_index add column inventory_mode varchar(16) default 'UNKNOWN' not null;
