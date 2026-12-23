-- Organization MCP / Skill catalog and scoped enablement overlays for desktop pull.
create table if not exists organization_tooling_catalog (
 organization_id varchar(128) primary key,
 revision bigint not null,
 catalog_json text not null
);
create table if not exists organization_tooling_assignments (
 organization_id varchar(128) not null,
 scope_type varchar(16) not null,
 scope_id varchar(128) not null,
 revision bigint not null,
 assignment_json text not null,
 primary key (organization_id, scope_type, scope_id)
);
create index if not exists organization_tooling_assignments_org_idx
 on organization_tooling_assignments(organization_id);
-- App role grants remain in deploy/postgres/runtime-grants.sql
-- (GRANT ... ON ALL TABLES), which delivery-bootstrap re-applies after migrations.
