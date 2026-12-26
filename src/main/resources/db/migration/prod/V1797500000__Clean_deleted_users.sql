delete from credentials_roles where user_name not in (select user_name from users);

delete from authorizations where user_name not in (select user_name from users);
