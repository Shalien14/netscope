package com.netscope.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.server.ConfigurableWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class ApiSecurityConfiguration {
    @Bean
    SecurityFilterChain apiSecurityFilterChain(
            HttpSecurity http,
            @Value("${netscope.api.remote-access-enabled:false}") boolean remoteAccessEnabled)
            throws Exception {
        http.cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        if (remoteAccessEnabled) {
            http.authorizeHttpRequests(auth -> auth
                            .requestMatchers(org.springframework.http.HttpMethod.OPTIONS, "/**").permitAll()
                            .anyRequest().authenticated())
                    .httpBasic(Customizer.withDefaults());
        } else {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        }
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${netscope.api.cors.allowed-origins:}") String allowedOrigins,
            @Value("${netscope.api.remote-access-enabled:false}") boolean remoteAccessEnabled) {
        CorsConfiguration cors = ApiCorsPolicy.create(allowedOrigins, remoteAccessEnabled);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/**", cors);
        source.registerCorsConfiguration("/v3/api-docs/**", cors);
        return source;
    }

    @Bean
    @ConditionalOnProperty(name = "netscope.api.remote-access-enabled", havingValue = "true")
    PasswordEncoder apiPasswordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    @ConditionalOnProperty(name = "netscope.api.remote-access-enabled", havingValue = "true")
    UserDetailsService apiUsers(
            @Value("${netscope.api.username:}") String username,
            @Value("${netscope.api.password:}") String password,
            PasswordEncoder passwordEncoder) {
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                    "Remote API access requires NETSCOPE_API_USERNAME and NETSCOPE_API_PASSWORD");
        }
        return new InMemoryUserDetailsManager(User.withUsername(username)
                .password(passwordEncoder.encode(password)).roles("API_READ").build());
    }

    @Bean
    @ConditionalOnProperty(name = "netscope.api.remote-access-enabled", havingValue = "false", matchIfMissing = true)
    UserDetailsService noRemoteApiUsers() {
        return new InMemoryUserDetailsManager();
    }

    @Bean
    WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> deploymentGuard(Environment environment) {
        String bindAddress = environment.getProperty("server.address", "127.0.0.1");
        boolean remoteEnabled = environment.getProperty(
                "netscope.api.remote-access-enabled", Boolean.class, false);
        boolean tlsEnabled = environment.getProperty("server.ssl.enabled", Boolean.class, false);
        String username = environment.getProperty("netscope.api.username", "");
        String password = environment.getProperty("netscope.api.password", "");
        ApiDeploymentGuard.validate(bindAddress, remoteEnabled, tlsEnabled, username, password);
        return factory -> { };
    }
}
