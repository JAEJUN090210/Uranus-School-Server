package com.uranus.school;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import({ TestcontainersConfiguration.class, ApiClient.class })
@SpringBootTest(properties = { "uranus.bootstrap-operator.login-id=operator",
		"uranus.bootstrap-operator.password=" + ApiClient.OPERATOR_TEMPORARY_PASSWORD })
@AutoConfigureMockMvc
public @interface IntegrationTest {

}
