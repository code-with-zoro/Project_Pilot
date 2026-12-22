alter table documents add column language varchar(60);
alter table documents add column active_generation int;
update documents set active_generation=(select max(c.generation) from document_chunks c where c.document_id=documents.id);
