package internship_registration.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/**
 * Upload limit of the server: the larger of the consent letter and photo limits (both in KB, from .env:
 * APP_CONSENT_MAX_KB and APP_PHOTO_MAX_KB). Anything bigger is refused before it is read (413).
 */
@Configuration
public class UploadConfig {

    @Value("${app.upload.consent-max-kb}")
    private long consentMaxKb;

    @Value("${app.upload.photo-max-kb}")
    private long photoMaxKb;

    @Bean
    public MultipartConfigElement multipartConfigElement() {
        if (consentMaxKb <= 0 || photoMaxKb <= 0) {
            throw new IllegalStateException("APP_CONSENT_MAX_KB and APP_PHOTO_MAX_KB in .env must be more than 0");
        }
        long maxKb = Math.max(consentMaxKb, photoMaxKb);
        MultipartConfigFactory factory = new MultipartConfigFactory();
        factory.setMaxFileSize(DataSize.ofKilobytes(maxKb));
        // A little extra for the other form fields of the request
        factory.setMaxRequestSize(DataSize.ofKilobytes(maxKb + 64));
        return factory.createMultipartConfig();
    }
}