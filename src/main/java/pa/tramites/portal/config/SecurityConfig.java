package pa.tramites.portal.config;

import static org.springframework.security.config.Customizer.withDefaults;

import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import pa.tramites.portal.comun.ProblemaHttp;
import pa.tramites.portal.seguridad.ContextoBufeteFilter;
import pa.tramites.portal.seguridad.CsrfCookieFilter;
import pa.tramites.portal.seguridad.ManejadoresSeguridad;
import pa.tramites.portal.seguridad.Nivel;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.PermisoMatriz;
import pa.tramites.portal.seguridad.RateLimitFilter;
import pa.tramites.portal.seguridad.SesionAbsolutaFilter;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Cadena de seguridad de la Fase 2: sesion de servidor en BD (Spring Session JDBC; inactividad 15 min, absoluta 8 h),
 * cookie HttpOnly + SameSite=Lax (+Secure en prod), CSRF por cookie {@code XSRF-TOKEN} legible por JS + cabecera
 * {@code X-XSRF-TOKEN}, limite de tasa y contexto de bufete tomado solo de la sesion. Cabeceras segun PLANIFICACION 7.9.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /** CSP del portal: sin scripts ni estilos en linea, sin CDNs. */
    public static final String CSP = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self'",
            "style-src-attr 'unsafe-inline'",
            "img-src 'self' data: blob:",
            "font-src 'self'",
            "connect-src 'self'",
            "frame-ancestors 'none'",
            "base-uri 'none'",
            "form-action 'self'",
            "object-src 'none'");

    private static final String PERMISSIONS_POLICY =
            "camera=(), microphone=(), geolocation=(), payment=(), usb=()";

    private static final String[] PAGINAS_PUBLICAS = {"/", "/*.html", "/login", "/login/", "/recuperar", "/recuperar/",
        "/alcance", "/alcance/", "/invitacion", "/invitacion/**", "/app",
        "/app/**", "/assets/**", "/brand/**", "/fonts/**", "/robots.txt", "/site.webmanifest", "/favicon.ico",
        "/boot.js", "/icons.svg", "/favicon.svg", "/error"};

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    CsrfTokenRepository csrfTokenRepository(@Value("${server.servlet.session.cookie.secure:false}") boolean secure) {
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repo.setCookiePath("/");
        repo.setCookieCustomizer(c -> c.sameSite("Lax").secure(secure));
        return repo;
    }

    @Bean
    SecurityFilterChain filtroSeguridad(HttpSecurity http, AppProperties props, ProblemaHttp problemas,
                                        ManejadoresSeguridad manejadores, SecurityContextRepository contextoRepo,
                                        CsrfTokenRepository csrfRepo, Clock reloj) throws Exception {
        http
            .securityContext(c -> c.securityContextRepository(contextoRepo))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
            .csrf(c -> c.csrfTokenRepository(csrfRepo).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .headers(h -> h
                .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                .contentTypeOptions(withDefaults())
                .frameOptions(f -> f.deny())
                .referrerPolicy(r -> r.policy(ReferrerPolicy.SAME_ORIGIN))
                .permissionsPolicyHeader(p -> p.policy(PERMISSIONS_POLICY))
                .crossOriginOpenerPolicy(c -> c.policy(CrossOriginOpenerPolicy.SAME_ORIGIN)))
            .authorizeHttpRequests(a -> {
                a.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll();
                // HEAD tambien (curl -I): mismas paginas publicas que GET.
                a.requestMatchers(HttpMethod.GET, PAGINAS_PUBLICAS).permitAll();
                a.requestMatchers(HttpMethod.HEAD, PAGINAS_PUBLICAS).permitAll();
                a.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll();
                a.requestMatchers(HttpMethod.HEAD, "/actuator/health", "/actuator/health/**").permitAll();
                a.requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll();
                a.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/recuperacion/solicitar",
                        "/api/v1/auth/recuperacion/restablecer").permitAll();
                // Segundo paso del login: no hay sesion autenticada; exigen el estado pendiente (clave ya verificada).
                a.requestMatchers(HttpMethod.POST, "/api/v1/auth/2fa/enrolar", "/api/v1/auth/2fa/activar",
                        "/api/v1/auth/2fa/verificar", "/api/v1/auth/2fa/recuperar", "/api/v1/auth/2fa/cancelar")
                        .permitAll();
                a.requestMatchers(HttpMethod.GET, "/api/v1/invitaciones/*").permitAll();
                a.requestMatchers(HttpMethod.POST, "/api/v1/invitaciones/*/aceptar").permitAll();
                if (props.docsPublicas()) {
                    a.requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui/**",
                            "/swagger-ui.html").permitAll();
                }
                // Autorizacion por URL ANTES de leer el cuerpo (defensa en profundidad con @PreAuthorize en los controladores).
                a.requestMatchers("/api/v1/equipo/miembros/**", "/api/v1/equipo/invitaciones/**")
                        .access(nivel(Permiso.GESTIONAR_EQUIPO, true));
                a.requestMatchers(HttpMethod.PUT, "/api/v1/bufete").access(nivel(Permiso.GESTIONAR_EQUIPO, true));
                a.requestMatchers("/api/v1/auditoria/**").access(nivel(Permiso.CONSULTAR_AUDITORIA, false));
                a.requestMatchers("/api/v1/proveedor/**").hasRole("PROVEEDOR");
                a.anyRequest().authenticated();
            })
            .exceptionHandling(e -> e.authenticationEntryPoint(manejadores).accessDeniedHandler(manejadores))
            .httpBasic(b -> b.disable())
            .formLogin(f -> f.disable())
            .logout(l -> l.disable())
            .requestCache(r -> r.disable());

        http.addFilterAfter(new SesionAbsolutaFilter(Duration.ofHours(props.sesion().absolutaHoras()), reloj),
                SecurityContextHolderFilter.class);
        http.addFilterBefore(new RateLimitFilter(props.limites().authPorMinuto(), problemas), CsrfFilter.class);
        http.addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class);
        http.addFilterAfter(new ContextoBufeteFilter(), AnonymousAuthenticationFilter.class);
        return http.build();
    }

    /** Decision por URL segun la matriz: {@code pleno} exige nivel P; si no, basta tener la capacidad (P, C o A). */
    private static AuthorizationManager<RequestAuthorizationContext> nivel(Permiso permiso, boolean pleno) {
        return (autenticacion, contexto) -> {
            Authentication a = autenticacion.get();
            boolean ok = a != null && a.isAuthenticated() && a.getPrincipal() instanceof UsuarioSesion u
                    && (pleno ? PermisoMatriz.mejor(u.roles(), permiso) == Nivel.P
                            : PermisoMatriz.puede(u.roles(), permiso));
            return new AuthorizationDecision(ok);
        };
    }
}
