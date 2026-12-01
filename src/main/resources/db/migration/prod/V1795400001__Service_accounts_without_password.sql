alter table users alter column password drop not null;

update users set password = null where user_name in (select user_name from credentials_roles where role = 'service');
