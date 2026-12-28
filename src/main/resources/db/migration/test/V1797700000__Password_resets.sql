create table password_resets
(
    user_name       varchar(48) primary key references users (user_name) on delete cascade,
    id              varchar(36) not null unique,
    requested_at    timestamptz not null,
    token_hash      varchar(64) unique,
    link_expires_at timestamptz
);
