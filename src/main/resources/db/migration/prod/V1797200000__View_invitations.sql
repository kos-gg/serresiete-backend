create table view_invitations
(
    token_hash varchar(64) primary key,
    view_id    varchar(48) not null,
    created_by varchar(48) not null,
    expires_at timestamptz not null,
    foreign key (view_id, created_by) references view_owners (view_id, owner) on delete cascade
);
