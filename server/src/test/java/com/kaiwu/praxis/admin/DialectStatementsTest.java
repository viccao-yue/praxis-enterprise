package com.kaiwu.praxis.admin;

import org.springframework.boot.test.context.SpringBootTest;

@PostgresBacked
@SpringBootTest(
        properties = {
            "workdsh.bootstrap.admin-email=" + DialectStatementCases.ADMIN,
            "workdsh.bootstrap.admin-password=" + DialectStatementCases.PASSWORD,
            "workdsh.secrets.service-key=" + DialectStatementCases.SERVICE_KEY,
            "workdsh.secrets.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
class DialectStatementsTest extends DialectStatementCases {}
