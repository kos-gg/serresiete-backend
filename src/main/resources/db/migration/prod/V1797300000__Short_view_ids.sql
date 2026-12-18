alter table view_entities drop constraint fk_view;
alter table view_entities add constraint fk_view
    foreign key (view_id) references views (id) on delete cascade on update cascade;

alter table wow_guilds drop constraint wow_guilds_view_id_fkey;
alter table wow_guilds add constraint wow_guilds_view_id_fkey
    foreign key (view_id) references views (id) on delete cascade on update cascade;

alter table view_owners drop constraint view_owners_view_id_fkey;
alter table view_owners add constraint view_owners_view_id_fkey
    foreign key (view_id) references views (id) on delete cascade on update cascade;

alter table view_followers drop constraint view_followers_view_id_fkey;
alter table view_followers add constraint view_followers_view_id_fkey
    foreign key (view_id) references views (id) on delete cascade on update cascade;

alter table view_invitations drop constraint view_invitations_view_id_created_by_fkey;
alter table view_invitations add constraint view_invitations_view_id_created_by_fkey
    foreign key (view_id, created_by) references view_owners (view_id, owner) on delete cascade on update cascade;

do
$$
    declare
        alphabet constant text := 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
        old_id            text;
        new_id            text;
    begin
        for old_id in select id from views
            loop
                loop
                    select string_agg(substr(alphabet, 1 + floor(random() * 62)::int, 1), '')
                    into new_id
                    from generate_series(1, 8);
                    exit when not exists (select 1 from views where id = new_id);
                end loop;
                update views set id = new_id where id = old_id;
            end loop;
    end
$$;

truncate events, skipped_events;
