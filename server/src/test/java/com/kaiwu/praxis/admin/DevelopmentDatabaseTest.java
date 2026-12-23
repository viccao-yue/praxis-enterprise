package com.kaiwu.praxis.admin;

import org.springframework.boot.test.context.SpringBootTest;

/**
 * The default profile: H2 in PostgreSQL mode created from {@code schema.sql}, as used by local
 * development and the packaged-server smoke. Everything else runs on PostgreSQL.
 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:development;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "workdsh.bootstrap.admin-email=" + DialectStatementCases.ADMIN,
            "workdsh.bootstrap.admin-password=" + DialectStatementCases.PASSWORD,
            "workdsh.secrets.service-key=" + DialectStatementCases.SERVICE_KEY,
            "workdsh.secrets.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
class DevelopmentDatabaseTest extends DialectStatementCases {}
