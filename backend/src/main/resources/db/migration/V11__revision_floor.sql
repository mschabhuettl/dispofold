-- The revisions a restore has left behind (docs/datenformat.md): at or above every revision handed out before the
-- last restore. Not in a backup and not replaced by a restore; a row created later starts above it, so that a page
-- opened before a restore never matches a revision handed out again.
create table revision_floor (
    id int primary key,
    revision bigint not null
);
insert into revision_floor (id, revision) values (1, 0);
