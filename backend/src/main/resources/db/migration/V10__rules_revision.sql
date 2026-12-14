-- Every save of the rules increments the revision; a save based on an older one is refused (two planners at once).
alter table rules add column revision bigint default 0 not null;
