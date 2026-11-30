-- Gives one instance at a time a subscription or a scheduled task.
create table leases
(
    name       text        not null primary key,
    holder     text        not null,
    expires_at timestamptz not null
);
