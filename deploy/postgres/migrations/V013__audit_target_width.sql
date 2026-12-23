-- Model provider ids are up to 64 characters and are recorded as the audit target.
alter table audit_events alter column target_id type varchar(64);
