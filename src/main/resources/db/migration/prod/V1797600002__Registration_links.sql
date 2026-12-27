alter table registrations add column token_hash varchar(64) unique;
alter table registrations add column link_expires_at timestamptz;
