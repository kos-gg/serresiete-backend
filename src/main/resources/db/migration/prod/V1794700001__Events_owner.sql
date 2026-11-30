-- Who started the operation of an event. Until now it was encoded in aggregate_root as /credentials/{owner}.
alter table events add column owner varchar(128);

update events set owner = substring(aggregate_root from length('/credentials/') + 1)
where aggregate_root like '/credentials/%';

-- Entity syncs (/entity/{id}) didn't record who asked for them. Only admin and service could start them, and both
-- can see any operation, so attributing them to service changes nothing for anyone.
update events set owner = 'service' where owner is null;

alter table events alter column owner set not null;
