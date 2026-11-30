create table skipped_events
(
    version        bigint       not null primary key,
    aggregate_root varchar(128) not null,
    operation_id   varchar(128) not null,
    owner          varchar(128) not null,
    event_type     varchar(128) not null,
    data           text         not null,
    reason         text         not null,
    skipped_at     timestamptz  not null
);
