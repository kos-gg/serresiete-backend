create table view_followers
(
    view_id     varchar(48) not null references views (id) on delete cascade,
    follower    varchar(48) not null references users (user_name) on delete cascade,
    followed_at timestamptz not null default now(),
    primary key (view_id, follower)
);
