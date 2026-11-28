-- The last solve of the month ended at its time limit before its move limit, so the plan depends on the speed of the
-- machine. Not part of the plan document, as issued.
alter table plan add column time_limit_reached boolean default false not null;
