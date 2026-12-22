create extension if not exists vector;
alter table document_chunks add column embedding vector not null;
