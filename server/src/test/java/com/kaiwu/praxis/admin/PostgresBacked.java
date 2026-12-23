package com.kaiwu.praxis.admin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * Runs a Spring test with the delivered {@code enterprise-postgres} profile against its own
 * migrated PostgreSQL database.
 *
 * <p>No two test classes share a context, so each is closed after its class; otherwise the idle
 * connection pools of finished classes use up the server's connections.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ActiveProfiles("enterprise-postgres")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ContextConfiguration(initializers = PostgresTestDatabase.class)
public @interface PostgresBacked {}
