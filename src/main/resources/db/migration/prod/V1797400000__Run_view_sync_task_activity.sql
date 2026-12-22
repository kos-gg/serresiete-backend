insert into activities values('run view sync task');

insert into roles_activities values('user', 'run view sync task');

delete from roles_activities where role = 'service' and activity = 'run task';
