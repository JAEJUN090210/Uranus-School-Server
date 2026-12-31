package com.uranus.school.developer;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.open.OpenCaller;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** 외부 프로그램이 쓰는 조회 API. 앱의 로그인과 섞이지 않게 따로 확인하며, 자료를 바꾸는 요청은 모두 막는다. */
@Configuration(proxyBeanMethods = false)
class OpenApiSecurityConfig {

	@Bean
	@Order(1)
	SecurityFilterChain openApi(HttpSecurity http, ApiKeyAccess access,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
		return http.securityMatcher("/api/open/**")
			// 쿠키가 아니라 키로 확인하므로 CSRF 대상이 아니다.
			.csrf(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.requestCache(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests.requestMatchers(HttpMethod.GET, "/api/open/v1/**")
				.authenticated()
				.anyRequest()
				.denyAll())
			.exceptionHandling(errors -> errors.accessDeniedHandler(
					(request, response, ex) -> exceptionResolver.resolveException(request, response, null, ex)))
			.addFilterBefore(new ApiKeyFilter(access, exceptionResolver), AuthorizationFilter.class)
			.build();
	}

	/** 빈으로 등록하면 다른 주소에도 적용되므로 이 설정에서만 만든다. */
	private static final class ApiKeyFilter extends OncePerRequestFilter {

		private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

		private final ApiKeyAccess access;

		private final HandlerExceptionResolver exceptionResolver;

		ApiKeyFilter(ApiKeyAccess access, HandlerExceptionResolver exceptionResolver) {
			this.access = access;
			this.exceptionResolver = exceptionResolver;
		}

		@Override
		protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
				throws ServletException, IOException {
			OpenCaller caller;
			try {
				caller = access.check(request);
			}
			catch (ApiException ex) {
				retryAfter(ex.code(), response);
				exceptionResolver.resolveException(request, response, null, ex);
				return;
			}
			SecurityContext context = SecurityContextHolder.createEmptyContext();
			context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(caller, null, List.of()));
			SecurityContextHolder.setContext(context);
			chain.doFilter(request, response);
		}

		/** 다시 호출할 수 있을 때까지의 초. */
		private static void retryAfter(ErrorCode code, HttpServletResponse response) {
			ZonedDateTime now = ZonedDateTime.now(ZONE);
			ZonedDateTime next = switch (code) {
				case API_MINUTE_LIMIT -> now.withSecond(0).withNano(0).plusMinutes(1);
				case API_DAILY_LIMIT -> LocalDate.now(ZONE).plusDays(1).atStartOfDay(ZONE);
				default -> null;
			};
			if (next != null) {
				response.setHeader(HttpHeaders.RETRY_AFTER,
						String.valueOf(Duration.between(now, next).toSeconds() + 1));
			}
		}

	}

}
