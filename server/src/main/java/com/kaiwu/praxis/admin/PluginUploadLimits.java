package com.kaiwu.praxis.admin;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.boot.web.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/**
 * Plugin {@code .tgz} uploads need a higher cap than the 12MB default used by other requests. The
 * servlet limit is raised so those archives can be stored; the upload handler still enforces {@link
 * PluginArchives#MAX_ARCHIVE_BYTES}.
 */
@Configuration
public class PluginUploadLimits {
    @Bean
    MultipartConfigElement multipartConfigElement() {
        var factory = new MultipartConfigFactory();
        factory.setMaxFileSize(DataSize.ofBytes(PluginArchives.MAX_ARCHIVE_BYTES));
        factory.setMaxRequestSize(DataSize.ofMegabytes(65));
        return factory.createMultipartConfig();
    }
}
