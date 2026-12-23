package com.kaiwu.praxis.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL is the only delivered database. H2 in PostgreSQL mode remains for local development
 * and the packaged-server smoke, and differs only in its upsert syntax.
 */
@Component
public class DatabaseDialect {
    private final boolean h2;

    public DatabaseDialect(@Value("${spring.datasource.url}") String url) {
        h2 = url.startsWith("jdbc:h2:");
    }

    public boolean postgres() {
        return !h2;
    }

    public String initializeTransportRecord() {
        if (h2)
            return "merge into server_transport_records t using (values (?)) s(k) on t.record_key=s.k when not matched then insert(record_key,revision,encrypted_value) values(s.k,0,'')";
        return "insert into server_transport_records(record_key,revision,encrypted_value) values (?,0,'') on conflict(record_key) do nothing";
    }

    public String upsertSecret() {
        if (h2)
            return "merge into member_secrets(organization_id,member_id,credential_ref,encrypted_value) key(organization_id,member_id,credential_ref) values (?,?,?,?)";
        return "insert into member_secrets(organization_id,member_id,credential_ref,encrypted_value) values (?,?,?,?)"
                + " on conflict(organization_id,member_id,credential_ref) do update set encrypted_value=excluded.encrypted_value";
    }
}
