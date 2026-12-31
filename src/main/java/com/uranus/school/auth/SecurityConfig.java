package com.uranus.school.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Set;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.uranus.school.common.Authorities;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
class SecurityConfig {

	private static final Set<String> TOKEN_ENDPOINTS = Set.of("/api/v1/auth/login", "/api/v1/auth/refresh",
			"/api/v1/auth/logout", "/api/v1/developer/auth/github", "/api/v1/developer/auth/refresh",
			"/api/v1/developer/auth/logout");

	@Bean
	SecurityFilterChain api(HttpSecurity http,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
		return http
			// 쿠키가 아니라 Authorization 헤더로 인증하므로 CSRF 대상이 아니다.
			.csrf(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.requestCache(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests.requestMatchers(TOKEN_ENDPOINTS.toArray(String[]::new))
				.permitAll()
				.requestMatchers("/actuator/health/**")
				.permitAll()
				// 학생은 로그인하지 않고 학교 코드로 조회한다.
				.requestMatchers("/api/v1/student/**")
				.permitAll()
				.requestMatchers("/api/v1/teacher/**")
				.hasAnyRole("TEACHER", "SCHOOL_ADMIN")
				// 개발자는 계정이 없으므로 제외한다.
				.requestMatchers("/api/v1/auth/me", "/api/v1/auth/password")
				.hasAnyAuthority(Authorities.PASSWORD_CHANGE, "ROLE_OPERATOR", "ROLE_SCHOOL_ADMIN", "ROLE_TEACHER")
				.requestMatchers("/api/v1/developer/**")
				.hasRole(AccessTokens.DEVELOPER)
				.requestMatchers("/api/v1/operator/**")
				.hasRole("OPERATOR")
				.requestMatchers("/api/v1/admin/**")
				.hasRole("SCHOOL_ADMIN")
				.anyRequest()
				.denyAll())
			.oauth2ResourceServer(server -> server.bearerTokenResolver(bearerTokenResolver())
				.jwt(jwt -> jwt.jwtAuthenticationConverter(authenticationConverter()))
				.authenticationEntryPoint(
						(request, response, ex) -> exceptionResolver.resolveException(request, response, null, ex)))
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint(
						(request, response, ex) -> exceptionResolver.resolveException(request, response, null, ex))
				.accessDeniedHandler(
						(request, response, ex) -> exceptionResolver.resolveException(request, response, null, ex)))
			.build();
	}

	/** 만료된 액세스 토큰을 함께 보내도 로그인과 갱신은 할 수 있게 한다. */
	private static BearerTokenResolver bearerTokenResolver() {
		BearerTokenResolver resolver = new DefaultBearerTokenResolver();
		return request -> TOKEN_ENDPOINTS.contains(request.getRequestURI()) ? null : resolver.resolve(request);
	}

	private static JwtAuthenticationConverter authenticationConverter() {
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::authorities);
		return converter;
	}

	private static List<GrantedAuthority> authorities(Jwt jwt) {
		boolean mustChangePassword = !Boolean.FALSE.equals(jwt.getClaimAsBoolean(CurrentAccount.MUST_CHANGE_PASSWORD));
		return List.of(new SimpleGrantedAuthority(mustChangePassword ? Authorities.PASSWORD_CHANGE
				: "ROLE_" + jwt.getClaimAsString(CurrentAccount.ROLE)));
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	SecretKey jwtKey(AuthProperties properties) {
		byte[] key;
		if (properties.jwtSecret().isBlank()) {
			LoggerFactory.getLogger(SecurityConfig.class)
				.warn("URANUS_JWT_SECRET이 없어 임시 서명 키를 사용합니다. 서버를 여러 대 실행하는 운영 환경에서는 반드시 설정하세요.");
			key = new byte[32];
			new SecureRandom().nextBytes(key);
		}
		else {
			key = properties.jwtSecret().getBytes(StandardCharsets.UTF_8);
			if (key.length < 32) {
				throw new IllegalStateException("URANUS_JWT_SECRET은 32바이트 이상이어야 합니다.");
			}
		}
		return new SecretKeySpec(key, "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtKey) {
		return NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
	}

}
