create table registrations
(
    id           varchar(36) primary key,
    email        varchar(254) not null unique,
    requested_at timestamptz  not null
);
