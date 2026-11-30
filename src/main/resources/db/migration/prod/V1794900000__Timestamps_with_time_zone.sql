-- Stored as ISO-8601 text until now, so they were compared as strings.
alter table events alter column timestamp drop default;
alter table events alter column timestamp type timestamptz using timestamp::timestamptz;

alter table tasks alter column inserted type timestamptz using inserted::timestamptz;
