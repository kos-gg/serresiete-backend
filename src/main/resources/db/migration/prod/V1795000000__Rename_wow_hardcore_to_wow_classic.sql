alter table wow_hardcore_entities rename to wow_classic_entities;
alter index wow_hardcore_characters_pkey rename to wow_classic_entities_pkey;

update views set game = 'wow_classic' where game = 'wow_hc';
update data_cache set game = 'wow_classic' where game = 'wow_hc';
update wow_guilds set game = 'wow_classic' where game = 'wow_hc';

update data_cache
set data = replace(data, '"type":"wow_hc"', '"type":"wow_classic"')
where data like '%"type":"wow\_hc"%';

update tasks set type = 'cacheWowClassicDataTask' where type = 'cacheWowHcDataTask';
update tasks set type = 'updateWowClassicGuilds' where type = 'updateWowHardcoreGuilds';

update subscriptions set name = 'sync-wow-classic' where name = 'sync-wow-hc';
delete from leases where name = 'subscription:sync-wow-hc';

update events
set data = replace(data, '"game":"WOW_HC"', '"game":"WOW_CLASSIC"')
where data like '%"game":"WOW\_HC"%';

update skipped_events
set data = replace(data, '"game":"WOW_HC"', '"game":"WOW_CLASSIC"')
where data like '%"game":"WOW\_HC"%';
