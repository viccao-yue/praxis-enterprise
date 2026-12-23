-- Split MCP / Skill catalogs so each has an independent CAS revision.
create table if not exists organization_tooling_mcp (
 organization_id varchar(128) primary key,
 revision bigint not null,
 mcps_json text not null
);
create table if not exists organization_tooling_skills (
 organization_id varchar(128) primary key,
 revision bigint not null,
 skills_json text not null
);

-- Combined catalog from V011 is retired; re-save from console if needed.
drop table if exists organization_tooling_catalog;
