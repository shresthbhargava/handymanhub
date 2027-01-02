package com.handymanhub.identity.security;

import com.handymanhub.identity.User;

import com.handymanhub.identity.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// WHAT CHANGED:
//
// The old config had:  .requestMatchers("/api/v1/auth/**").permitAll()
// This allowed EVERYTHING under /auth — including /logout.
// But /logout MUST be protected (we need to know WHO is logging out).
//
// THE FIX: Replace the wildcard with specific public endpoints,
// and let /auth/logout fall through to .anyRequest().authenticated()
//
// BEFORE:
//   /api/v1/auth/**     → permitAll  (too broad — /logout was unprotected!)
//
// AFTER:
//   POST /auth/register  → permitAll  (anyone can create account)
//   POST /auth/login     → permitAll  (anyone can login)
//   POST /auth/refresh   → permitAll  (access token is expired, that's the point)
//   POST /auth/logout    → authenticated  (falls through to anyRequest)
//   GET  /auth/**        → would be 405 (no GET handlers exist, harmless)
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    // The marketplace reads: worker listings, reviews, skills, verified contractors.
    private static final String[] MARKETPLACE_READS = {
            "/api/v1/skills/**", "/api/v1/workers/**", "/api/v1/contractors/verified", "/api/v1/reviews/**"};

    private static final String[] CUSTOMER_OWN = {"/api/v1/me/account", "/api/v1/me/account/**",
            "/api/v1/me/addresses", "/api/v1/me/addresses/**", "/api/v1/me/problems", "/api/v1/me/problems/**"};

    private final JwtFilter jwtFilter;
    private final UserRepository userRepository;
    // False on the pilot server (the pilot profile, application-pilot.yml), which has no marketplace:
    // the reads above are then admin-only, so no listing, linked or still
    // pending its link, reaches anyone else.
    private final boolean marketplacePublic;

    public SecurityConfig(JwtFilter jwtFilter, UserRepository userRepository,
                          @Value("${app.marketplace.public:true}") boolean marketplacePublic) {
        this.jwtFilter = jwtFilter;
        this.userRepository = userRepository;
        this.marketplacePublic = marketplacePublic;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        AuthorizationManager<RequestAuthorizationContext> marketplaceReads = marketplacePublic
                ? (authentication, context) -> new AuthorizationDecision(true)
                : AuthorityAuthorizationManager.hasRole("ADMIN");
        // Spring MVC answers HEAD with the GET handler, so HEAD closes with GET.
        // On a public marketplace it stays as before: any logged-in caller.
        AuthorizationManager<RequestAuthorizationContext> marketplaceHeads = marketplacePublic
                ? AuthenticatedAuthorizationManager.authenticated()
                : marketplaceReads;
        http
                // Uses the corsFilter bean from CorsConfig.
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> { auth
                        // Errors sent with sendError() are forwarded to /error. JwtFilter
                        // doesn't run on that dispatch, so without this every 403 (and
                        // any other error) reached clients as a 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()

                        // CORS preflight — browsers send OPTIONS before every cross-origin request
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();

                    // No marketplace on the pilot server: bookings and reviews, by any
                    // method, are admin-only too. A listing still pending its link is not
                    // yet private, and a booking's response names its worker.
                    if (!marketplacePublic) {
                        auth.requestMatchers("/api/v1/bookings/**", "/api/v1/reviews/**",
                                "/api/v1/me/reviews", "/api/v1/me/feedback").hasRole("ADMIN");
                        // Nor a customer's account, saved addresses or problem reports.
                        auth.requestMatchers(CUSTOMER_OWN).denyAll();
                    }

                    auth
                        // ── CHANGED: specific auth endpoints instead of wildcard ──
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/refresh").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/pin-login").permitAll()
                        // NOTE: /api/v1/auth/logout is NOT here → falls to anyRequest().authenticated()

                        // Swagger docs (public for developer convenience)
                        .requestMatchers("/swagger-ui/**").permitAll()
                        .requestMatchers("/swagger-ui.html").permitAll()
                        .requestMatchers("/api-docs/**").permitAll()
                        .requestMatchers("/v3/api-docs/**").permitAll()

                        // Actuator health (public — Render needs this to detect if app is alive)
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/").permitAll()
                        // Actuator info is less sensitive but still not for anonymous users.
                        // Falls through to anyRequest().authenticated() if you want it protected.

                        // The pilot app's lists and the caller's own profile: before
                        // the public rules below. Every method, so HEAD is covered
                        // too. /api/v1/admin/mentors is covered by the admin rule.
                        .requestMatchers("/api/v1/me/profile").authenticated()
                        // A customer's own account, saved addresses and problem reports.
                        // Every method (DELETE too, before the admin-only DELETE rule below).
                        // Whose address or report is checked in the services.
                        .requestMatchers(CUSTOMER_OWN).hasRole("CUSTOMER")
                        .requestMatchers("/api/v1/pilot/workers").hasAnyRole("ADMIN", "ASSESSOR", "MENTOR")

                        // A worker's scores: before the public worker listings below, which
                        // would also match. Every method, so HEAD is covered too. Whose
                        // scores is checked in SkillCardService.
                        .requestMatchers("/api/v1/workers/*/competency").hasAnyRole("WORKER", "ADMIN")
                        .requestMatchers("/api/v1/me/skill-card").hasRole("WORKER")
                        // A worker's own consent: read where they stand, and agree to a newer
                        // version. Recording one for them is under /admin/**, below.
                        .requestMatchers("/api/v1/me/consent").hasRole("WORKER")
                        // The finished jobs a worker can add photos of (evidence module).
                        .requestMatchers("/api/v1/me/bookings/attachable").hasRole("WORKER")
                        // A worker's own bookings: list and move. Every method.
                        .requestMatchers("/api/v1/me/bookings/**").hasRole("WORKER")
                        // Customer ratings: a customer's own reviews, a worker's own feedback.
                        .requestMatchers("/api/v1/me/reviews").hasRole("CUSTOMER")
                        .requestMatchers("/api/v1/me/feedback").hasRole("WORKER")
                        // A worker's own passport: issue and revoke. Every method.
                        .requestMatchers("/api/v1/me/passport", "/api/v1/me/passport/**").hasRole("WORKER")

                        // Anyone checks a passport: its keys (HEAD closes with GET) and
                        // whether it is still current. POST, so the pid stays out of URLs.
                        .requestMatchers(HttpMethod.GET, "/api/v1/passport/keys").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/v1/passport/keys").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/passport/status").permitAll()

                        // Marketplace reads: public (anyone can browse), or admin-only
                        // where app.marketplace.public is false. Pilot participants'
                        // listings are hidden from non-admins either way (ListingVisibility).
                        .requestMatchers(HttpMethod.GET, MARKETPLACE_READS).access(marketplaceReads)
                        .requestMatchers(HttpMethod.HEAD, MARKETPLACE_READS).access(marketplaceHeads)
                        .requestMatchers(HttpMethod.GET, "/api/v1/trades/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/consent/**").permitAll()

                        // Admin-only endpoints
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // A worker's booking history includes customer names and home
                        // addresses, so by listing id it is admin-only. A worker reads
                        // their own under /me/bookings. Every method: HEAD runs the GET handler.
                        .requestMatchers("/api/v1/bookings/worker/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/contractors/*/verify").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/**").hasRole("ADMIN")

                        // Assessment: before the evidence rule below, which would also
                        // match the first. Which items is checked in AssessmentService.
                        .requestMatchers(HttpMethod.POST, "/api/v1/evidence/*/assessments").hasRole("MENTOR")
                        .requestMatchers("/api/v1/assessments/**").hasRole("MENTOR")
                        .requestMatchers("/api/v1/me/evidence").hasRole("WORKER")

                        // Blinded practical tests: only assessors record them; no
                        // worker, mentor or customer reads them, by any method.
                        .requestMatchers(HttpMethod.POST, "/api/v1/pilot/practical-tests").hasRole("ASSESSOR")
                        .requestMatchers("/api/v1/pilot/practical-tests").hasAnyRole("ADMIN", "ASSESSOR")
                        // The tasks assessors test on: meant to be independent of evidence, so
                        // no worker or mentor sees them. Every method. Made and frozen under
                        // /api/v1/admin/practical-test-lists, by the admin rule above.
                        .requestMatchers("/api/v1/pilot/practical-test-lists", "/api/v1/pilot/practical-test-lists/**")
                                .hasAnyRole("ADMIN", "ASSESSOR")

                        // The research export names no one, but covers everyone.
                        .requestMatchers("/api/v1/pilot/export/**").hasRole("ADMIN")

                        // Who may read or write one item is checked in EvidenceService.
                        .requestMatchers("/api/v1/evidence/**").hasAnyRole("WORKER", "MENTOR", "ADMIN")

                        // Anyone can self-register as a CUSTOMER, so "authenticated" is
                        // not a permission. Catalogue writes are admin-only...
                        .requestMatchers(HttpMethod.POST, "/api/v1/skills/**", "/api/v1/workers/**", "/api/v1/contractors/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/skills/**", "/api/v1/workers/**", "/api/v1/contractors/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/skills/**", "/api/v1/workers/**", "/api/v1/contractors/**").hasRole("ADMIN")
                        // ...and the customers API exposes every customer's email, phone
                        // and address. Customers get their own profile from /auth.
                        .requestMatchers("/api/v1/customers/**").hasRole("ADMIN")

                        // Everything else (including /auth/logout, /dashboard, bookings, etc.)
                        .anyRequest().authenticated();
                })
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/json");
                            response.getWriter().write(
                                    "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"No token provided or token is invalid\"}"
                            );
                        })
                        // Logged in but not allowed: JSON 403, same shape as the 401 above.
                        .accessDeniedHandler((request, response, deniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json");
                            response.getWriter().write(
                                    "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"You do not have permission to access this resource\"}"
                            );
                        })
                )
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public UserDetailsService userDetailsService() {
        return email -> userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService());
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}