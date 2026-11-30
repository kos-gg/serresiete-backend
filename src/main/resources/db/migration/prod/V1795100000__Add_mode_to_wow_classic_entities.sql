alter table wow_classic_entities add column mode varchar(32) not null default 'ERA_HARDCORE';
alter table wow_classic_entities alter column mode drop default;

alter table wow_classic_entities drop constraint uchc;
alter table wow_classic_entities add constraint uchc unique (blizzard_id, mode);

update views
set extra_arguments = '{"type":"wow_classic","mode":"ERA_HARDCORE","isGuild":'
    || case when extra_arguments like '%"isGuild":true%' then 'true' else 'false' end
    || '}'
where game = 'wow_classic';
