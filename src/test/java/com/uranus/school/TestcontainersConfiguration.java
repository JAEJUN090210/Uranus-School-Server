package com.uranus.school;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));
	}

	@Bean
	FakeGithub fakeGithub() {
		return new FakeGithub();
	}

	@Bean
	FakeFirebase fakeFirebase() {
		return new FakeFirebase();
	}

	@Bean
	DynamicPropertyRegistrar firebaseProperties(FakeFirebase firebase) {
		return registry -> {
			registry.add("uranus.firebase.key", firebase::key);
			registry.add("uranus.firebase.api-url", firebase::url);
		};
	}

	@Bean
	DynamicPropertyRegistrar githubProperties(FakeGithub github) {
		return registry -> {
			registry.add("uranus.github.client-id", () -> FakeGithub.CLIENT_ID);
			registry.add("uranus.github.client-secret", () -> FakeGithub.CLIENT_SECRET);
			registry.add("uranus.github.login-url", github::url);
			registry.add("uranus.github.api-url", github::url);
		};
	}

}
