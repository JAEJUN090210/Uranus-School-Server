package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** 주소를 알아내는 일은 톰캣이 하므로 서버를 실제로 켜서 확인한다. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ClientAddressTests {

	@LocalServerPort
	private int port;

	private final HttpClient client = HttpClient.newHttpClient();

	@Test
	void countsWrongCodesForEachPersonBehindTheWebServer() throws Exception {
		for (int i = 0; i < 11; i++) {
			assertThat(guess("203.0.113.7")).isEqualTo(404);
		}
		assertThat(guess("203.0.113.7")).as("여러 번 틀린 사람").isEqualTo(429);
		assertThat(guess("203.0.113.8")).as("같은 웹 서버를 쓰는 다른 사람").isEqualTo(404);
		assertThat(guess("198.51.100.1, 203.0.113.7")).as("앞에 다른 주소를 적어 속여도 프록시가 붙인 주소로 센다")
			.isEqualTo(429);
	}

	private int guess(String forwardedFor) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/student/school"))
			.header("X-School-Code", "WRONG234")
			.header("X-Forwarded-For", forwardedFor)
			.build();
		return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
	}

}
