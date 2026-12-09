alter table wow_guilds drop constraint wow_guilds_pkey;
alter table wow_guilds add primary key (blizzard_id, game);

update views set published = true where extra_arguments::jsonb ->> 'isGuild' = 'true';
