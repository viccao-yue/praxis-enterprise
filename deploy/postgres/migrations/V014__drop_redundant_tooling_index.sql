-- The primary key (organization_id, scope_type, scope_id) already serves lookups by organization.
drop index if exists organization_tooling_assignments_org_idx;
