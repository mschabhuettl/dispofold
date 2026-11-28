-- When the plan of a month was last printed or exported (null: never). Not part of the plan document, so that it
-- changes neither the export format nor whether the plan is up to date.
alter table plan add column issued timestamp;
