create table view_owners
(
    view_id   varchar(48) not null references views (id) on delete cascade,
    owner     varchar(48) not null,
    joined_at timestamptz not null default now(),
    primary key (view_id, owner)
);

insert into view_owners (view_id, owner)
select id, owner
from views;

alter table views drop column owner;
