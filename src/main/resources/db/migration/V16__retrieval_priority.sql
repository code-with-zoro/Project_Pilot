alter table documents add column priority varchar(12) default 'NORMAL' not null
    check (priority in ('HIGH','NORMAL','LOW','DISABLED'));
