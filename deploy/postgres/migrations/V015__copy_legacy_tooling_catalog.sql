-- V012 drops organization_tooling_catalog without copying it. If that table is still
-- present, move its MCP and Skill lists into the split catalogs, then drop it.
-- Databases that already ran the current V012 no longer have the table; this is a no-op.
do $$
begin
  if to_regclass('public.organization_tooling_catalog') is null then
    return;
  end if;
  insert into organization_tooling_mcp(organization_id, revision, mcps_json)
  select organization_id, revision,
         coalesce(nullif(catalog_json::json ->> 'mcps', ''), '[]')
    from organization_tooling_catalog
  on conflict (organization_id) do nothing;
  insert into organization_tooling_skills(organization_id, revision, skills_json)
  select organization_id, revision,
         coalesce(nullif(catalog_json::json ->> 'skills', ''), '[]')
    from organization_tooling_catalog
  on conflict (organization_id) do nothing;
  drop table organization_tooling_catalog;
end $$;
