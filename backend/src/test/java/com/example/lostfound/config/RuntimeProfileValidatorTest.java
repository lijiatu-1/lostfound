package com.example.lostfound.config;

import com.example.lostfound.LostFoundApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuntimeProfileValidatorTest {
    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void acceptsOnlyExplicitSingleSupportedProfile(String profile) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        assertThatCode(() -> validator(environment)
                .postProcessBeanFactory(new DefaultListableBeanFactory())).doesNotThrowAnyException();
    }

    @Test
    void acceptsDefaultProductionButNotImplicitDevelopment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setDefaultProfiles("prod");
        assertThatCode(() -> validator(environment)
                .postProcessBeanFactory(new DefaultListableBeanFactory())).doesNotThrowAnyException();
        environment.setDefaultProfiles("dev");
        assertThatThrownBy(() -> validator(environment)
                .postProcessBeanFactory(new DefaultListableBeanFactory()))
                .hasMessage(RuntimeProfileValidator.ERROR);
    }

    private RuntimeProfileValidator validator(MockEnvironment environment) {
        RuntimeProfileValidator validator = new RuntimeProfileValidator();
        validator.setEnvironment(environment);
        return validator;
    }

    @Test
    void rejectsMixedProfilesBeforeCreatingApplicationBeans() {
        AtomicInteger created = new AtomicInteger();
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod", "dev"))
                .withUserConfiguration(RuntimeProfileValidator.class, MarkerConfiguration.class)
                .withBean(AtomicInteger.class, () -> created)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasMessage(RuntimeProfileValidator.ERROR);
                    assertThat(created).hasValue(0);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod,dev", "dev,prod", "dev,staging", "prod,staging", "staging", "test"})
    void actualBootStartupRejectsUnsafeProfilesBeforeMissingDatabaseConfiguration(String profiles) {
        SpringApplication application = new SpringApplication(LostFoundApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setDefaultProperties(Map.of("logging.level.root", "OFF"));
        assertThatThrownBy(() -> application.run("--spring.profiles.active=" + profiles))
                .hasMessage(RuntimeProfileValidator.ERROR);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MarkerConfiguration {
        @Bean
        Object initializationMarker(AtomicInteger created) {
            created.incrementAndGet();
            return new Object();
        }
    }
}
