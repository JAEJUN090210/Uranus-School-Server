package com.uranus.school.common;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** 모든 오류를 같은 형식(RFC 9457)으로 응답한다. 앱은 code 값으로 오류를 구분한다. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	@ExceptionHandler
	ResponseEntity<ProblemDetail> handle(ApiException ex) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(ex.code().status, ex.getMessage());
		body.setProperty("code", ex.code().name());
		ex.properties().forEach(body::setProperty);
		return ResponseEntity.status(ex.code().status).body(body);
	}

	/** DB 제약 조건 위반을 사용자가 이해할 수 있는 오류로 바꾼다. */
	@ExceptionHandler
	ResponseEntity<ProblemDetail> handle(DataIntegrityViolationException ex) {
		String state = ex.getMostSpecificCause() instanceof SQLException cause ? cause.getSQLState() : "";
		return switch (state) {
			case "23505" -> respond(ErrorCode.DUPLICATE);
			case "23503" -> respond(ErrorCode.REFERENCE_CONFLICT);
			case "23P01" -> respond(ErrorCode.TERM_OVERLAP);
			default -> throw ex;
		};
	}

	@ExceptionHandler
	ResponseEntity<ProblemDetail> handle(AuthenticationException ex) {
		return respond(ErrorCode.UNAUTHENTICATED);
	}

	@ExceptionHandler
	ResponseEntity<ProblemDetail> handle(AccessDeniedException ex) {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		boolean mustChangePassword = authentication != null && authentication.getAuthorities()
			.stream()
			.anyMatch(authority -> Authorities.PASSWORD_CHANGE.equals(authority.getAuthority()));
		return respond(mustChangePassword ? ErrorCode.PASSWORD_CHANGE_REQUIRED : ErrorCode.FORBIDDEN);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		Map<String, String> fields = new LinkedHashMap<>();
		ex.getBindingResult()
			.getFieldErrors()
			.forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
		ProblemDetail body = problem(ErrorCode.INVALID_REQUEST);
		body.setProperty("fields", fields);
		return ResponseEntity.badRequest().body(body);
	}

	@Override
	protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		return ResponseEntity.badRequest().body(problem(ErrorCode.INVALID_REQUEST));
	}

	/** Spring이 만든 오류 응답에도 code를 넣는다. */
	@Override
	protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
			WebRequest request) {
		if (body instanceof ProblemDetail problem) {
			problem.setProperty("code", status.value() == 404 ? ErrorCode.NOT_FOUND.name()
					: status.is4xxClientError() ? ErrorCode.INVALID_REQUEST.name() : "SERVER_ERROR");
		}
		return super.createResponseEntity(body, headers, status, request);
	}

	private static ResponseEntity<ProblemDetail> respond(ErrorCode code) {
		return ResponseEntity.status(code.status).body(problem(code));
	}

	private static ProblemDetail problem(ErrorCode code) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(code.status, code.message);
		body.setProperty("code", code.name());
		return body;
	}

}
