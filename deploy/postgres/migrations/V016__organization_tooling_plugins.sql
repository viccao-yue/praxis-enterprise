-- Organization plugin catalog and uploaded .tgz archives stored as bytea.
create table if not exists organization_tooling_plugins (
 organization_id varchar(128) primary key,
 revision bigint not null,
 plugins_json text not null
);
create table if not exists organization_tooling_plugin_archives (
 organization_id varchar(128) not null,
 plugin_id varchar(128) not null,
 sha256 varchar(64) not null,
 size_bytes bigint not null,
 archive_bytes bytea not null,
 primary key (organization_id, plugin_id)
);
