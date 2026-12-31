package com.uranus.school.developer;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("uranus.github")
record GithubProperties(String clientId, String clientSecret, String loginUrl, String apiUrl) {

	boolean configured() {
		return !clientId.isBlank() && !clientSecret.isBlank();
	}

}
