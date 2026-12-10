alter table wow_guilds add column mode text not null default 'DEFAULT';

update wow_guilds
set mode = views.extra_arguments::jsonb ->> 'mode'
from views
where wow_guilds.view_id = views.id
  and wow_guilds.game = 'WOW_CLASSIC';

alter table wow_guilds drop constraint wow_guilds_pkey;
alter table wow_guilds add primary key (blizzard_id, game, mode);
