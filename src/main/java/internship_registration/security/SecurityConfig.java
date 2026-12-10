package internship_registration.security;



import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity


public class SecurityConfig {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SecurityConfig.class);
    public SecurityConfig(JwtAuthenticationFilter jwtAuthFilter, CustomUserDetailsService customUserDetailsService) { this.jwtAuthFilter = jwtAuthFilter; this.customUserDetailsService = customUserDetailsService; }


    private final JwtAuthenticationFilter jwtAuthFilter;
    private final CustomUserDetailsService customUserDetailsService;

    // Websites allowed to call the API. Comes ONLY from CORS_ALLOWED_ORIGINS in .env (comma-separated), e.g.
    // CORS_ALLOWED_ORIGINS=https://internshipwale.com,https://www.internshipwale.com
    // Patterns such as https://*.vercel.app also work. If it is missing, the app does not start.
    @Value("${app.cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                // 1. Explicitly hook the CorsConfigurationSource bean
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests(auth -> auth
                        // 2. Allow all browser OPTIONS pre-flight checks unconditionally
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                        // 3. Authentication endpoints
                        .requestMatchers("/api/auth/**").permitAll()

                        // 4. Razorpay Webhook endpoint
                        .requestMatchers("/api/payment/webhook").permitAll()

                        // 5. Public dropdowns & master data
                        .requestMatchers("/api/public/**").permitAll()
                        .requestMatchers("/api/master/**").permitAll()

                        // 6. Restricted Super Admin Endpoints
                        .requestMatchers("/api/admin/**").hasAuthority("SUPER_ADMIN")

                        // 6b. Cyber cafe dashboard (own registered students)
                        .requestMatchers("/api/cyber-cafe/**").hasAuthority("CYBER_CAFE")

                        // 7. Authenticated Student, Payment, and User Endpoints
                        .requestMatchers("/api/student/**").authenticated()
                        .requestMatchers("/api/payment/**").authenticated()

                        // 8. Any other incoming requests require valid JWT
                        .anyRequest().authenticated()
                )
                .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // Only the websites listed in CORS_ALLOWED_ORIGINS. The old list ended with "*", which let ANY website
        // call this API from a visitor's browser.
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(o -> !o.isEmpty())
                .map(o -> o.endsWith("/") ? o.substring(0, o.length() - 1) : o)
                .toList();
        if (origins.isEmpty()) {
            throw new IllegalStateException(
                    "CORS_ALLOWED_ORIGINS is empty. Set it in .env, e.g. "
                            + "CORS_ALLOWED_ORIGINS=https://internshipwale.com,https://www.internshipwale.com");
        }
        log.info("CORS allowed origins: {}", origins);
        configuration.setAllowedOriginPatterns(origins);

        // Permitted HTTP methods
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));

        // Permitted HTTP headers
        configuration.setAllowedHeaders(Arrays.asList(
                "Authorization",
                "Content-Type",
                "X-Requested-With",
                "Accept",
                "Origin",
                "Access-Control-Request-Method",
                "Access-Control-Request-Headers"
        ));


        configuration.setExposedHeaders(Arrays.asList("Authorization", "Content-Disposition"));

        // Allow credentials (JWT Bearer tokens / cookies)
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(customUserDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}