package io.github.chipsking.talentforecast.user.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.interfaces.web.ErrorView;
import io.github.chipsking.talentforecast.user.interfaces.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   UserAuthFilter userAuthFilter,
                                                   InternalTokenFilter internalTokenFilter,
                                                   ObjectMapper objectMapper) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint((req, resp, ex) ->
                                writeError(req, resp, objectMapper, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "未登录或会话已失效"))
                        .accessDeniedHandler((req, resp, ex) ->
                                writeError(req, resp, objectMapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "当前账号无权执行该操作"))
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers("/internal/v1/**").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(internalTokenFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(userAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private static void writeError(HttpServletRequest req, HttpServletResponse resp, ObjectMapper objectMapper,
                                   HttpStatus status, String code, String message) throws IOException {
        resp.setStatus(status.value());
        resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resp.setContentType(MediaType.APPLICATION_JSON_VALUE);
        Object attr = req.getAttribute(RequestIdFilter.HEADER_NAME);
        String requestId = attr != null ? attr.toString() : (MDC.get(RequestIdFilter.MDC_KEY) == null ? "" : MDC.get(RequestIdFilter.MDC_KEY));
        resp.getWriter().write(objectMapper.writeValueAsString(ErrorView.of(code, message, requestId)));
    }
}
